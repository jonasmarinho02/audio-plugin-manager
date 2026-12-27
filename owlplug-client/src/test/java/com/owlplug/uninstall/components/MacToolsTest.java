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

import static com.owlplug.uninstall.TestPlugins.installed;
import static com.owlplug.uninstall.TestPlugins.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.owlplug.uninstall.TestPlugins;
import com.owlplug.uninstall.model.FileCategory;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.model.RemovalItem;
import com.owlplug.uninstall.model.Residue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class MacToolsTest {

  @TempDir
  Path directory;

  private static void run(String script) throws IOException, InterruptedException {
    try {
      Process process = new ProcessBuilder("sh", "-c", script).inheritIO().start();
      assertEquals(0, process.waitFor());
    } catch (IOException e) {
      assumeTrue(false, "No shell available");
    }
  }

  @Test
  void scriptsRemoveThenRestoreNamesWithSpecialCharacters() throws Exception {
    Path original = directory.resolve("It's $(touch x) `a` & b.vst3");
    Path untouched = directory.resolve("b.vst3");
    write(original.resolve("Contents/data"), "data");
    write(untouched, "other");
    Path backup = directory.resolve("backup/plugin.vst3");
    FileTree.copy(original, backup);
    Path staged = directory.resolve(".staged");

    // A single shell: its start-up is very slow on Windows
    run(ShellScripts.remove(original, staged)
        + "if [ -e " + ShellScripts.quote(original.toString().replace('\\', '/')) + " ]; then exit 1; fi\n"
        + ShellScripts.restore(backup, staged, original, null, null));
    assertFalse(Files.exists(staged));
    assertTrue(Files.exists(untouched));

    assertEquals(FileTree.snapshot(backup), FileTree.snapshot(original));
    assertFalse(Files.exists(directory.resolve("x")));
  }

  @Test
  void pathsAreQuoted() {
    assertEquals("'a'\\''b'", ShellScripts.quote("a'b"));
    assertThrows(IllegalArgumentException.class, () -> ShellScripts.quote("a\nb"));
    List<String> command = MacPrivilegedShell.command("script", "prompt");
    assertEquals(List.of("script", "prompt"), command.subList(command.size() - 2, command.size()));
  }

  @Test
  void receiptsAreResolvedFromTheirInstallLocation() {
    Set<Path> files = PkgutilReceipts.parseFiles(
        List.of("package-id: com.acme.pkg", "version: 1.0", "volume: /", "location: Library/Audio/Plug-Ins/VST3"),
        List.of("Synth.vst3", "Synth.vst3/Contents", ""));

    assertEquals(Set.of(Path.of("/Library/Audio/Plug-Ins/VST3/Synth.vst3"),
        Path.of("/Library/Audio/Plug-Ins/VST3/Synth.vst3/Contents")), files);
  }

  @Test
  void residuesRequireEvidence() throws IOException {
    TestPlugins plugins = new TestPlugins(directory);
    Path removed = plugins.pluginRoot().resolve("VST3/Gone.vst3");
    Path cache = plugins.library().resolve("Caches/com.acme.gone");
    write(cache.resolve("data"), "cache");
    Path settings = plugins.library().resolve("Preferences/com.acme.gone.plist");
    write(settings, "settings");
    write(plugins.library().resolve("Caches/com.acme.unknown/data"), "never removed by OwlPlug");
    write(plugins.library().resolve("Application Support/Acme/data"), "data");
    OperationRecord history = new OperationRecord("op", "Test", 1);
    OperationItem item = new OperationItem(0, new RemovalItem("Gone", removed, "com.acme.gone", removed,
        FileCategory.PLUGIN, 0, "test", List.of()));
    item.setStatus(ItemStatus.REMOVED);
    history.getItems().add(item);
    Path missing = plugins.pluginRoot().resolve("VST3/Missing.vst3");

    List<Residue> residues = new ResidueScanner(plugins.macLibrary())
        .scan(List.of(installed(missing, "Missing", null)), List.of(plugins.pluginRoot()), List.of(history));

    assertEquals(Set.of(cache, settings, missing), residues.stream().map(Residue::path).collect(Collectors.toSet()));
    assertFalse(residues.stream().filter(r -> r.path().equals(settings)).findFirst().orElseThrow().isRemovable());

    // Reinstalled in another format: the cache is in use again
    Path reinstalled = plugins.bundle("Components/Gone.component", "com.acme.gone");
    assertTrue(new ResidueScanner(plugins.macLibrary()).scan(List.of(installed(reinstalled, "Gone", null)),
        List.of(plugins.pluginRoot()), List.of(history)).isEmpty());
  }
}
