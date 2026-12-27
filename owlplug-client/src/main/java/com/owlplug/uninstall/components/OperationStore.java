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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stores operation journals and backups. Each operation owns a directory:
 * <pre>
 * backups/&lt;operation&gt;/operation.json     journal
 * backups/&lt;operation&gt;/&lt;item&gt;.json        content of the item, with checksums
 * backups/&lt;operation&gt;/files/&lt;item&gt;/...   backup of the item
 * </pre>
 */
public class OperationStore {

  private static final Logger log = LoggerFactory.getLogger(OperationStore.class);
  private static final String JOURNAL = "operation.json";

  private final Path directory;
  private final JsonMapper mapper = JsonMapper.builder().build();

  public OperationStore(Path directory) {
    this.directory = directory;
  }

  public Path getDirectory() {
    return directory;
  }

  /**
   * Prevents concurrent operations, including from another OwlPlug instance.
   *
   * @return the lock to close at the end of the operation
   * @throws IOException if another operation is running
   */
  public AutoCloseable lock() throws IOException {
    Files.createDirectories(directory);
    FileChannel channel = FileChannel.open(directory.resolve(".lock"),
        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    FileLock lock = null;
    try {
      lock = channel.tryLock();
    } catch (OverlappingFileLockException e) {
      log.debug("Lock already held by this process", e);
    }
    if (lock == null) {
      channel.close();
      throw new IOException("Another uninstall or restore operation is already running");
    }
    return channel;
  }

  /**
   * Writes the journal. The previous version stays readable if the write is interrupted.
   */
  public void save(OperationRecord operation) throws IOException {
    write(directoryOf(operation.getId()).resolve(JOURNAL), operation);
  }

  /**
   * Returns recorded operations, the most recent first.
   */
  public List<OperationRecord> findAll() {
    List<OperationRecord> operations = new ArrayList<>();
    if (!Files.isDirectory(directory)) {
      return operations;
    }
    try (Stream<Path> directories = Files.list(directory)) {
      for (Path journal : directories.map(d -> d.resolve(JOURNAL)).filter(Files::isRegularFile).toList()) {
        try {
          OperationRecord operation = mapper.readValue(journal.toFile(), OperationRecord.class);
          // The identifier is used as a directory name: never trust another one than the actual location
          operation.setId(journal.getParent().getFileName().toString());
          operations.add(operation);
        } catch (IOException e) {
          log.error("Operation journal can't be read: {}", journal, e);
        }
      }
    } catch (IOException e) {
      log.error("Operation history can't be read: {}", directory, e);
    }
    operations.sort(Comparator.comparing(OperationRecord::getStartedAt).reversed());
    return operations;
  }

  /**
   * Reads the journal of an operation.
   *
   * @throws IOException if the operation is unknown
   */
  public OperationRecord find(String id) throws IOException {
    return findAll().stream().filter(o -> o.getId().equals(id)).findFirst()
        .orElseThrow(() -> new IOException("Unknown operation " + id));
  }

  public void saveContent(OperationRecord operation, OperationItem item, List<FileTree.Entry> content)
      throws IOException {
    write(directoryOf(operation.getId()).resolve(item.getId() + ".json"), content);
  }

  public List<FileTree.Entry> loadContent(OperationRecord operation, OperationItem item) throws IOException {
    return mapper.readValue(directoryOf(operation.getId()).resolve(item.getId() + ".json").toFile(),
        new TypeReference<>() { });
  }

  /**
   * Returns the backup location of an item. The original file name is kept, so that a backup
   * can also be restored by hand.
   */
  public Path backupOf(OperationRecord operation, OperationItem item) {
    return directoryOf(operation.getId()).resolve("files").resolve(String.valueOf(item.getId()))
        .resolve(Path.of(item.getPath()).getFileName().toString());
  }

  /**
   * Permanently deletes an operation, including its backups.
   */
  public void delete(String id) throws IOException {
    FileTree.delete(directoryOf(id));
  }

  private Path directoryOf(String id) {
    if (!id.matches("[A-Za-z0-9-]+")) {
      throw new IllegalArgumentException("Invalid operation identifier: " + id);
    }
    return directory.resolve(id);
  }

  private void write(Path file, Object value) throws IOException {
    Files.createDirectories(file.getParent());
    Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
    try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
        StandardOpenOption.TRUNCATE_EXISTING)) {
      ByteBuffer content = ByteBuffer.wrap(mapper.writeValueAsBytes(value));
      while (content.hasRemaining()) {
        channel.write(content);
      }
      channel.force(true);
    }
    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
  }
}
