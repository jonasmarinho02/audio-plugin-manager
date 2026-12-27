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

import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.model.RemovalItem;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Removes files with a verified backup, and restores them.
 *
 * <p>Each item goes through the same steps, recorded in a journal before they happen:
 * copy to the backup, checksum verification, rename of the original, deletion. A failure only affects
 * its own item, which is put back in place. {@link #recover()} applies the same rule to operations
 * interrupted by a crash.</p>
 */
public class RemovalEngine {

  private static final Logger log = LoggerFactory.getLogger(RemovalEngine.class);
  private static final long DISK_SPACE_MARGIN = 100L * 1024 * 1024;

  private final OperationStore store;
  private final SafePathPolicy policy;
  private final PrivilegedShell privilegedShell;

  /**
   * Creates an engine.
   *
   * @param store           journals and backups
   * @param policy          locations where files can be removed
   * @param privilegedShell used for items the current user can't remove
   */
  public RemovalEngine(OperationStore store, SafePathPolicy policy, PrivilegedShell privilegedShell) {
    this.store = store;
    this.policy = policy;
    this.privilegedShell = privilegedShell;
  }

  /**
   * Receives the progress of an operation.
   */
  public interface Progress {
    void update(int done, int total, String message);
  }

  /** Step of an operation, exposed to simulate interruptions in tests. */
  enum Step {
    COPIED, VERIFIED, STAGED, DELETED, RESTORE_COPIED
  }

  void onStep(Step step, OperationItem item) {
    log.debug("{} {}", step, item.getPath());
  }

  /**
   * Removes items one by one. Failures are reported on each item and don't stop the operation.
   *
   * @param title     operation title displayed in history
   * @param items     items to remove
   * @param progress  progress listener
   * @param cancelled checked between items: remaining items are skipped once it returns true
   * @return the journal of the operation
   * @throws IOException if the operation can't start or can't be recorded
   */
  public OperationRecord remove(String title, List<RemovalItem> items, Progress progress,
                                BooleanSupplier cancelled) throws IOException {
    try (AutoCloseable lock = store.lock()) {
      OperationRecord operation = new OperationRecord(newIdentifier(), title, System.currentTimeMillis());
      for (RemovalItem item : items) {
        operation.getItems().add(new OperationItem(operation.getItems().size(), item));
      }
      store.save(operation);

      // Plugins first: some support files can only be removed once the plugins using them are gone
      List<OperationItem> privileged = new ArrayList<>();
      int done = 0;
      for (int i = 0; i < items.size(); i++) {
        if (items.get(i).onlyAfterRemoved().isEmpty()) {
          OperationItem item = operation.getItems().get(i);
          progress.update(done++, items.size(), "Removing " + item.getOwner());
          removeItem(operation, item, cancelled, privileged);
        }
      }
      removePrivileged(operation, privileged, progress, done, items.size());

      privileged.clear();
      for (int i = 0; i < items.size(); i++) {
        if (!items.get(i).onlyAfterRemoved().isEmpty()) {
          OperationItem item = operation.getItems().get(i);
          progress.update(done++, items.size(), "Removing files of " + item.getOwner());
          if (items.get(i).onlyAfterRemoved().stream().anyMatch(FileTree::exists)) {
            item.update(ItemStatus.SKIPPED, "Kept: a plugin using it is still installed");
            store.save(operation);
          } else {
            removeItem(operation, item, cancelled, privileged);
          }
        }
      }
      removePrivileged(operation, privileged, progress, done, items.size());

      operation.setCompletedAt(System.currentTimeMillis());
      store.save(operation);
      progress.update(items.size(), items.size(), "Completed");
      return operation;
    } catch (IOException | RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException(e);
    }
  }

  private void removeItem(OperationRecord operation, OperationItem item, BooleanSupplier cancelled,
                          List<OperationItem> privileged) throws IOException {
    Path original = Path.of(item.getPath());
    Path backup = store.backupOf(operation, item);
    try {
      if (cancelled.getAsBoolean()) {
        item.update(ItemStatus.SKIPPED, "Cancelled before removal");
        return;
      }
      if (!FileTree.exists(original)) {
        item.update(ItemStatus.SKIPPED, "Already removed: the file does not exist");
        return;
      }
      policy.check(original, item.getCategory());

      backup(operation, item, original, backup);
      item.update(ItemStatus.BACKED_UP, null);
      store.save(operation);

      item.update(ItemStatus.REMOVING, null);
      store.save(operation);
      if (needsPrivileges(original)) {
        privileged.add(item);
        return;
      }
      deleteOriginal(operation, item, original, backup);
    } catch (IOException | RuntimeException e) {
      log.error("{} can't be removed", original, e);
      item.update(ItemStatus.FAILED, explain(e));
    }
    discardUselessBackup(item, backup);
    store.save(operation);
  }

  private void backup(OperationRecord operation, OperationItem item, Path original, Path backup) throws IOException {
    List<FileTree.Entry> content = FileTree.snapshot(original);
    long size = content.stream().mapToLong(FileTree.Entry::size).sum();
    if (Files.getFileStore(store.getDirectory()).getUsableSpace() < size + DISK_SPACE_MARGIN) {
      throw new IOException("Not enough disk space to create the backup");
    }
    item.setSize(size);
    PosixFileAttributeView view = Files.getFileAttributeView(original, PosixFileAttributeView.class,
        LinkOption.NOFOLLOW_LINKS);
    if (view != null) {
      PosixFileAttributes attributes = view.readAttributes();
      item.setFileOwner(attributes.owner().getName());
      item.setFileGroup(attributes.group().getName());
    }
    store.saveContent(operation, item, content);
    Files.createDirectories(backup.getParent());
    FileTree.copy(original, backup);
    onStep(Step.COPIED, item);
    if (!FileTree.snapshot(backup).equals(content)) {
      throw new IOException("The backup does not match the original");
    }
    onStep(Step.VERIFIED, item);
  }

  /**
   * Deletes an original whose backup is verified. It is first renamed, which either fully succeeds or
   * changes nothing, then deleted. If the deletion stops half-way, the original is rebuilt.
   */
  private void deleteOriginal(OperationRecord operation, OperationItem item, Path original, Path backup)
      throws IOException {
    Path staged = stagedPath(operation, original);
    Files.move(original, staged, StandardCopyOption.ATOMIC_MOVE);
    onStep(Step.STAGED, item);
    try {
      deleteStaged(staged);
    } catch (IOException e) {
      log.error("{} was partially removed, putting it back", original, e);
      if (putBack(operation, item, original, staged, backup)) {
        item.update(ItemStatus.FAILED, explain(e) + ". The original was put back in place");
      } else {
        item.update(ItemStatus.INCOMPLETE, explain(e) + ". Restore it from the history");
      }
      return;
    }
    onStep(Step.DELETED, item);
    item.update(ItemStatus.REMOVED, null);
  }

  /** Overridden in tests to simulate a deletion failure. */
  void deleteStaged(Path staged) throws IOException {
    FileTree.delete(staged);
  }

  private boolean putBack(OperationRecord operation, OperationItem item, Path original, Path staged, Path backup) {
    try {
      if (FileTree.exists(original)) {
        return false;
      }
      FileTree.copy(backup, staged);
      if (!FileTree.snapshot(staged).equals(store.loadContent(operation, item))) {
        return false;
      }
      Files.move(staged, original, StandardCopyOption.ATOMIC_MOVE);
      return true;
    } catch (IOException e) {
      log.error("{} can't be put back", original, e);
      return false;
    }
  }

  private boolean needsPrivileges(Path original) throws IOException {
    return privilegedShell.isAvailable() && !Files.isSymbolicLink(original)
        && !FileTree.summarize(original).removable();
  }

  /** Removes all protected items at once, so that the user is asked for authorization only one time. */
  private void removePrivileged(OperationRecord operation, List<OperationItem> items, Progress progress,
                                int done, int total) throws IOException {
    if (items.isEmpty()) {
      return;
    }
    progress.update(done, total, "Waiting for administrator authorization");
    String error = "The system refused the removal";
    try {
      StringBuilder script = new StringBuilder();
      for (OperationItem item : items) {
        Path original = Path.of(item.getPath());
        script.append(ShellScripts.remove(original, stagedPath(operation, original)));
      }
      privilegedShell.run(script.toString(), "OwlPlug needs to remove " + items.size()
          + " item(s) installed for all users. A backup has been created.");
    } catch (IOException | RuntimeException e) {
      log.error("Privileged removal failed", e);
      error = explain(e);
    }
    // The outcome of each item is observed on disk rather than deduced from the script result
    for (OperationItem item : items) {
      Path original = Path.of(item.getPath());
      Path staged = stagedPath(operation, original);
      Path backup = store.backupOf(operation, item);
      if (FileTree.exists(staged)) {
        item.update(ItemStatus.INCOMPLETE, error + ". Remaining files: " + staged);
      } else if (FileTree.exists(original)) {
        item.update(ItemStatus.FAILED, error);
      } else {
        item.update(ItemStatus.REMOVED, null);
      }
      discardUselessBackup(item, backup);
    }
    store.save(operation);
  }

  /**
   * Restores every removed item of an operation. Existing files are never overwritten.
   *
   * @param operationId operation to undo
   * @param progress    progress listener
   * @return the updated journal
   * @throws IOException if the operation is unknown, not restorable, or can't be recorded
   */
  public OperationRecord restore(String operationId, Progress progress) throws IOException {
    try (AutoCloseable lock = store.lock()) {
      OperationRecord operation = store.find(operationId);
      List<OperationItem> items = operation.getItems().stream().filter(i -> i.getStatus().isRestorable()).toList();
      if (operation.isInProgress() || items.isEmpty()) {
        throw new IOException("There is nothing to restore in this operation");
      }
      Map<OperationItem, ItemStatus> previous = items.stream()
          .collect(Collectors.toMap(Function.identity(), OperationItem::getStatus));
      List<OperationItem> privileged = new ArrayList<>();
      int done = 0;
      for (OperationItem item : items) {
        progress.update(done++, items.size(), "Restoring " + item.getOwner());
        try {
          restoreItem(operation, item, privileged);
        } catch (IOException | RuntimeException e) {
          log.error("{} can't be restored", item.getPath(), e);
          item.update(previous.get(item), "Not restored: " + explain(e));
        }
        store.save(operation);
      }
      restorePrivileged(operation, privileged, previous);
      progress.update(items.size(), items.size(), "Completed");
      return operation;
    } catch (IOException | RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException(e);
    }
  }

  private void restoreItem(OperationRecord operation, OperationItem item, List<OperationItem> privileged)
      throws IOException {
    Path original = Path.of(item.getPath());
    Path backup = store.backupOf(operation, item);
    policy.check(original, item.getCategory());
    if (FileTree.exists(original)) {
      throw new IOException("a file already exists at the original location");
    }
    List<FileTree.Entry> content = store.loadContent(operation, item);
    if (!FileTree.exists(backup) || !FileTree.snapshot(backup).equals(content)) {
      throw new IOException("the backup is missing or damaged");
    }

    item.update(ItemStatus.RESTORING, null);
    store.save(operation);
    if (privilegedShell.isAvailable() && !Files.isWritable(existingParent(original))) {
      privileged.add(item);
      return;
    }
    Files.createDirectories(original.getParent());
    Path staged = stagedPath(operation, original);
    if (FileTree.exists(staged)) {
      FileTree.delete(staged);
    }
    try {
      FileTree.copy(backup, staged);
      onStep(Step.RESTORE_COPIED, item);
      if (!FileTree.snapshot(staged).equals(content)) {
        throw new IOException("the restored copy does not match the backup");
      }
      Files.move(staged, original, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException e) {
      FileTree.delete(staged);
      throw e;
    }
    item.update(ItemStatus.RESTORED, null);
  }

  private void restorePrivileged(OperationRecord operation, List<OperationItem> items,
                                 Map<OperationItem, ItemStatus> previous) throws IOException {
    if (items.isEmpty()) {
      return;
    }
    String error = "the system refused the operation";
    try {
      StringBuilder script = new StringBuilder();
      for (OperationItem item : items) {
        Path original = Path.of(item.getPath());
        script.append(ShellScripts.restore(store.backupOf(operation, item), stagedPath(operation, original),
            original, item.getFileOwner(), item.getFileGroup()));
      }
      privilegedShell.run(script.toString(), "OwlPlug needs to restore " + items.size()
          + " item(s) installed for all users.");
    } catch (IOException | RuntimeException e) {
      log.error("Privileged restoration failed", e);
      error = explain(e);
    }
    for (OperationItem item : items) {
      if (FileTree.exists(Path.of(item.getPath()))) {
        item.update(ItemStatus.RESTORED, null);
      } else {
        item.update(previous.get(item), "Not restored: " + error);
      }
    }
    store.save(operation);
  }

  /**
   * Brings interrupted operations back to a consistent state: an item whose removal was not finished is put back in
   * place, an item fully removed stays restorable.
   *
   * @return interrupted operations
   */
  public List<OperationRecord> recover() {
    List<OperationRecord> recovered = new ArrayList<>();
    try (AutoCloseable lock = store.lock()) {
      for (OperationRecord operation : store.findAll()) {
        boolean restoring = operation.count(ItemStatus.RESTORING) > 0;
        if (!operation.isInProgress() && !restoring) {
          continue;
        }
        log.warn("Recovering interrupted operation {}", operation.getId());
        for (OperationItem item : operation.getItems()) {
          recoverItem(operation, item);
        }
        operation.setInterrupted(true);
        operation.setCompletedAt(System.currentTimeMillis());
        store.save(operation);
        recovered.add(operation);
      }
    } catch (Exception e) {
      log.error("Interrupted operations can't be recovered", e);
    }
    return recovered;
  }

  private void recoverItem(OperationRecord operation, OperationItem item) throws IOException {
    Path original = Path.of(item.getPath());
    Path staged = stagedPath(operation, original);
    Path backup = store.backupOf(operation, item);
    switch (item.getStatus()) {
      case PENDING, BACKED_UP -> item.update(ItemStatus.SKIPPED, "Interrupted before removal");
      case REMOVING -> {
        if (FileTree.exists(staged)) {
          item.update(putBack(operation, item, original, staged, backup) ? ItemStatus.FAILED : ItemStatus.INCOMPLETE,
              "Interrupted during removal");
        } else if (FileTree.exists(original)) {
          item.update(ItemStatus.SKIPPED, "Interrupted before removal");
        } else {
          item.update(ItemStatus.REMOVED, null);
        }
      }
      case RESTORING -> {
        // The final rename is atomic: if the original is there, it is complete
        if (FileTree.exists(original)) {
          item.update(ItemStatus.RESTORED, null);
        } else {
          item.update(ItemStatus.REMOVED, "Restoration was interrupted");
          try {
            FileTree.delete(staged);
          } catch (IOException e) {
            log.warn("Temporary files can't be removed: {}", staged, e);
          }
        }
      }
      default -> {
        return;
      }
    }
    discardUselessBackup(item, backup);
  }

  /** The original is still in place: its backup only takes disk space. */
  private void discardUselessBackup(OperationItem item, Path backup) {
    if (item.getStatus() == ItemStatus.FAILED || item.getStatus() == ItemStatus.SKIPPED) {
      try {
        FileTree.delete(backup.getParent());
      } catch (IOException e) {
        log.warn("Backup can't be deleted: {}", backup, e);
      }
    }
  }

  /** Hidden name without plugin extension, in the same directory, so that hosts ignore it. */
  static Path stagedPath(OperationRecord operation, Path original) {
    return original.resolveSibling("." + original.getFileName() + "." + operation.getId() + ".owlplug-tmp");
  }

  private static Path existingParent(Path path) {
    Path parent = path.getParent();
    while (!Files.exists(parent) && parent.getParent() != null) {
      parent = parent.getParent();
    }
    return parent;
  }

  private static String explain(Exception e) {
    if (e instanceof AccessDeniedException denied) {
      return "Permission denied, or file in use: " + denied.getFile();
    }
    if (e instanceof NoSuchFileException missing) {
      return "File not found: " + missing.getFile();
    }
    return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
  }

  private static String newIdentifier() {
    return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-"
        + UUID.randomUUID().toString().substring(0, 8);
  }
}
