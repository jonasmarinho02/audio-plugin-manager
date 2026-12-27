/* OwlPlug
 * Copyright (C) 2021 Arthur <dropsnorz@gmail.com>
 *
 * This file is part of OwlPlug.
 *
 * OwlPlug is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License version 3
 * as published by the Free Software Foundation.
 *
 * OwlPlug is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with OwlPlug.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.owlplug.uninstall.components;

import static com.owlplug.uninstall.TestPlugins.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.owlplug.uninstall.TestPlugins;
import com.owlplug.uninstall.components.RemovalEngine.Step;
import com.owlplug.uninstall.model.FileCategory;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.model.RemovalItem;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

public class RemovalEngineTest {

  /** Not caught by the engine, like a process that stops. */
  private static class Crash extends Error {
  }

  @TempDir
  Path directory;
  private TestPlugins plugins;
  private OperationStore store;
  private SafePathPolicy policy;
  private Path first;
  private Path second;
  private Path third;

  @BeforeEach
  void setUp() throws IOException {
    directory = directory.toRealPath();
    plugins = new TestPlugins(directory);
    store = new OperationStore(directory.resolve("data/backups"));
    policy = new SafePathPolicy(List.of(plugins.pluginRoot().resolve("VST3")), plugins.macLibrary(),
        directory.resolve("data"));
    first = plugins.bundle("VST3/One.vst3", "com.acme.one");
    second = plugins.bundle("VST3/Two.vst3", "com.acme.two");
    third = plugins.bundle("VST3/Three.vst3", "com.acme.three");
  }

  private RemovalEngine engine() {
    return new RemovalEngine(store, policy, PrivilegedShell.NONE);
  }

  private static RemovalItem item(Path path, FileCategory category, Path... after) {
    return new RemovalItem(path.getFileName().toString(), path, null, path, category, 0, "test", List.of(after));
  }

  private static RemovalItem plugin(Path path) {
    return item(path, FileCategory.PLUGIN);
  }

  private static OperationRecord remove(RemovalEngine engine, RemovalItem... items) throws IOException {
    return engine.remove("Test", List.of(items), (done, total, message) -> { }, () -> false);
  }

  private static List<ItemStatus> statuses(OperationRecord operation) {
    return operation.getItems().stream().map(OperationItem::getStatus).toList();
  }

  private void assertNoTemporaryFile() throws IOException {
    try (Stream<Path> files = Files.walk(plugins.library())) {
      assertTrue(files.noneMatch(f -> f.toString().endsWith(".owlplug-tmp")));
    }
  }

  @Test
  void singlePluginIsRemovedThenRestoredIdentically() throws IOException {
    List<FileTree.Entry> content = FileTree.snapshot(first);

    OperationRecord operation = remove(engine(), plugin(first));

    assertEquals(List.of(ItemStatus.REMOVED), statuses(operation));
    assertFalse(Files.exists(first));
    assertTrue(Files.exists(second));
    assertEquals(content, FileTree.snapshot(store.backupOf(operation, operation.getItems().getFirst())));

    OperationRecord restored = engine().restore(operation.getId(), (done, total, message) -> { });
    assertEquals(List.of(ItemStatus.RESTORED), statuses(restored));
    assertEquals(content, FileTree.snapshot(first));
    assertNoTemporaryFile();
    assertThrows(IOException.class, () -> engine().restore(operation.getId(), (done, total, message) -> { }));
  }

  @Test
  void batchIsRemoved() throws IOException {
    OperationRecord operation = remove(engine(), plugin(first), plugin(second), plugin(third));

    assertEquals(3, operation.count(ItemStatus.REMOVED));
    assertTrue(Stream.of(first, second, third).noneMatch(Files::exists));
    assertEquals(3, store.find(operation.getId()).count(ItemStatus.REMOVED));
  }

  @Test
  void backupIsVerifiedBeforeAnythingIsRemoved() throws IOException {
    RemovalEngine engine = new RemovalEngine(store, policy, PrivilegedShell.NONE) {
      @Override
      void onStep(Step step, OperationItem item) {
        if (step == Step.COPIED || step == Step.VERIFIED) {
          assertTrue(Files.exists(first));
        }
        if (step == Step.COPIED) {
          Path backup = findBackup(directory.resolve("data/backups"), "image.txt");
          try {
            Files.writeString(backup, "damaged");
          } catch (IOException e) {
            throw new AssertionError(e);
          }
        }
      }
    };

    OperationRecord operation = remove(engine, plugin(first));

    assertEquals(List.of(ItemStatus.FAILED), statuses(operation));
    assertTrue(Files.exists(first.resolve("Contents/Resources/image.txt")));
    assertFalse(operation.isRestorable());
  }

  private static Path findBackup(Path root, String name) {
    try (Stream<Path> files = Files.walk(root)) {
      return files.filter(f -> f.endsWith(name)).findFirst().orElseThrow();
    } catch (IOException e) {
      throw new AssertionError(e);
    }
  }

  @Test
  void permissionFailureInBatchPutsThePluginBackAndContinues() throws IOException {
    List<FileTree.Entry> content = FileTree.snapshot(second);
    RemovalEngine engine = new RemovalEngine(store, policy, PrivilegedShell.NONE) {
      @Override
      void deleteStaged(Path staged) throws IOException {
        if (staged.getFileName().toString().contains("Two")) {
          // Half of the content is already gone when the failure occurs
          FileTree.delete(staged.resolve("Contents/MacOS"));
          throw new AccessDeniedException(staged.toString());
        }
        super.deleteStaged(staged);
      }
    };

    OperationRecord operation = remove(engine, plugin(first), plugin(second), plugin(third));

    assertEquals(List.of(ItemStatus.REMOVED, ItemStatus.FAILED, ItemStatus.REMOVED), statuses(operation));
    assertTrue(operation.getItems().get(1).getMessage().startsWith("Permission denied"));
    assertEquals(content, FileTree.snapshot(second));
    assertNoTemporaryFile();
  }

  @Test
  void refusedAuthorizationKeepsThePlugin() throws IOException {
    PrivilegedShell refusing = new PrivilegedShell() {
      @Override
      public boolean isAvailable() {
        return true;
      }

      @Override
      public void run(String script, String prompt) throws IOException {
        throw new IOException("Administrator authorization was cancelled");
      }
    };
    // Windows ignores the read-only flag of directories: the protected case is only checked where it exists
    OperationRecord operation;
    boolean readOnly = second.toFile().setWritable(false) && !Files.isWritable(second);
    try {
      operation = remove(new RemovalEngine(store, policy, refusing), plugin(first), plugin(second));
    } finally {
      second.toFile().setWritable(true);
    }

    assertEquals(ItemStatus.REMOVED, operation.getItems().getFirst().getStatus());
    if (readOnly) {
      assertEquals(ItemStatus.FAILED, operation.getItems().get(1).getStatus());
      assertEquals("Administrator authorization was cancelled", operation.getItems().get(1).getMessage());
      assertTrue(Files.exists(second));
    }
  }

  @Test
  void missingFileIsSkipped() throws IOException {
    FileTree.delete(first);

    OperationRecord operation = remove(engine(), plugin(first), plugin(second), plugin(second));

    // The same file requested twice is not an error either
    assertEquals(List.of(ItemStatus.SKIPPED, ItemStatus.REMOVED, ItemStatus.SKIPPED), statuses(operation));
  }

  @Test
  void sharedFileIsKeptWhenOneOfItsPluginsRemains() throws IOException {
    Path cache = plugins.library().resolve("Caches/com.acme.one");
    write(cache.resolve("data"), "cache");
    RemovalEngine engine = new RemovalEngine(store, policy, PrivilegedShell.NONE) {
      @Override
      void deleteStaged(Path staged) throws IOException {
        throw new AccessDeniedException(staged.toString());
      }
    };

    OperationRecord operation = remove(engine, item(cache, FileCategory.CACHE, first), plugin(first));

    assertEquals(List.of(ItemStatus.SKIPPED, ItemStatus.FAILED), statuses(operation));
    assertTrue(Files.exists(cache.resolve("data")));
  }

  @ParameterizedTest
  @EnumSource(value = Step.class, names = {"COPIED", "VERIFIED", "STAGED", "DELETED"})
  void interruptedRemovalIsRecovered(Step interruption) throws IOException {
    List<FileTree.Entry> content = FileTree.snapshot(first);
    RemovalEngine engine = new RemovalEngine(store, policy, PrivilegedShell.NONE) {
      @Override
      void onStep(Step step, OperationItem item) {
        if (step == interruption) {
          throw new Crash();
        }
      }
    };
    assertThrows(Crash.class, () -> remove(engine, plugin(first), plugin(second)));

    assertEquals(1, engine().recover().size());

    OperationRecord operation = store.findAll().getFirst();
    assertTrue(operation.isInterrupted());
    assertFalse(operation.isInProgress());
    assertTrue(Files.exists(second));
    assertNoTemporaryFile();
    if (interruption == Step.DELETED) {
      assertFalse(Files.exists(first));
      engine().restore(operation.getId(), (done, total, message) -> { });
    }
    assertEquals(content, FileTree.snapshot(first));
    assertTrue(engine().recover().isEmpty());
  }

  @Test
  void interruptedRestorationCanBeRetried() throws IOException {
    OperationRecord operation = remove(engine(), plugin(first));
    RemovalEngine engine = new RemovalEngine(store, policy, PrivilegedShell.NONE) {
      @Override
      void onStep(Step step, OperationItem item) {
        throw new Crash();
      }
    };
    assertThrows(Crash.class, () -> engine.restore(operation.getId(), (done, total, message) -> { }));

    engine().recover();
    assertFalse(Files.exists(first));
    assertNoTemporaryFile();
    engine().restore(operation.getId(), (done, total, message) -> { });
    assertTrue(Files.exists(first));
  }

  @Test
  void restorationNeverOverwritesNorUsesADamagedBackup() throws IOException {
    OperationRecord operation = remove(engine(), plugin(first), plugin(second));
    write(first.resolve("new.txt"), "reinstalled");
    write(store.backupOf(operation, operation.getItems().get(1)).resolve("Contents/Resources/image.txt"), "damaged");

    OperationRecord restored = engine().restore(operation.getId(), (done, total, message) -> { });

    assertEquals(List.of(ItemStatus.REMOVED, ItemStatus.REMOVED), statuses(restored));
    assertEquals(1, FileTree.snapshot(first).stream().filter(e -> e.type().equals("F")).count());
    assertFalse(Files.exists(second));
  }

  @Test
  void cancellationStopsBeforeTheNextFile() throws IOException {
    int[] checks = {0};
    OperationRecord operation = engine().remove("Test", List.of(plugin(first), plugin(second)),
        (done, total, message) -> { }, () -> checks[0]++ > 0);

    assertEquals(List.of(ItemStatus.REMOVED, ItemStatus.SKIPPED), statuses(operation));
    assertTrue(Files.exists(second));
  }

  @Test
  void concurrentOperationIsRefused() throws Exception {
    try (AutoCloseable lock = store.lock()) {
      assertThrows(IOException.class, () -> remove(engine(), plugin(first)));
    }
    assertTrue(Files.exists(first));
    assertEquals(1, remove(engine(), plugin(first)).count(ItemStatus.REMOVED));
  }

  @Test
  void unsafeLocationsAreRefused() throws IOException {
    Path vendor = plugins.library().resolve("Application Support/Acme");
    write(vendor.resolve("Synth/data"), "data");
    Path root = plugins.pluginRoot().resolve("VST3");
    write(root.resolve("notes.txt"), "text");

    OperationRecord operation = remove(engine(),
        item(vendor, FileCategory.SUPPORT),
        item(root, FileCategory.DIRECTORY),
        item(directory, FileCategory.DIRECTORY),
        plugin(root.resolve("notes.txt")),
        plugin(plugins.bundle("Components/Other.component", "com.acme.other")),
        item(root.resolve("One.vst3/../Two.vst3"), FileCategory.PLUGIN),
        item(first, FileCategory.LICENSE),
        item(first, FileCategory.PRESET),
        item(first, FileCategory.SHARED));

    assertEquals(operation.getItems().size(), operation.count(ItemStatus.FAILED));
    assertTrue(Files.exists(vendor.resolve("Synth/data")));
    assertTrue(Files.exists(first) && Files.exists(second));
  }
}
