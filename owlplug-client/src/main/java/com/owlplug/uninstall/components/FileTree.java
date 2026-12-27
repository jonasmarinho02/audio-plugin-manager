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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFileAttributeView;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;

/**
 * Copy, verification and removal of a file or a directory tree. Symbolic links are never followed.
 */
public final class FileTree {

  private FileTree() {
  }

  /**
   * Element of a tree.
   *
   * @param path   path relative to the root, using "/" separators, empty for the root itself
   * @param type   "D" for directories, "F" for files, "L" for symbolic links
   * @param size   file size
   * @param digest SHA-256 of a file, or target of a link
   */
  public record Entry(String path, String type, long size, String digest) {
  }

  public static boolean exists(Path path) {
    return Files.exists(path, LinkOption.NOFOLLOW_LINKS);
  }

  /**
   * Describes the whole content of a tree.
   *
   * @param root file or directory
   * @return entries sorted by path
   * @throws IOException if any element can't be read
   */
  public static List<Entry> snapshot(Path root) throws IOException {
    List<Entry> entries = new ArrayList<>();
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
        entries.add(new Entry(relative(root, dir), "D", 0, null));
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
        if (attrs.isSymbolicLink()) {
          entries.add(new Entry(relative(root, file), "L", 0, Files.readSymbolicLink(file).toString()));
        } else if (attrs.isRegularFile()) {
          entries.add(new Entry(relative(root, file), "F", attrs.size(), hash(file)));
        } else {
          throw new IOException("Special file can't be backed up: " + file);
        }
        return FileVisitResult.CONTINUE;
      }
    });
    Collections.sort(entries, (a, b) -> a.path().compareTo(b.path()));
    return entries;
  }

  /**
   * Copies a tree. Elements already present in the target are left untouched.
   */
  public static void copy(Path source, Path target) throws IOException {
    Files.walkFileTree(source, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
        Files.createDirectories(resolve(source, target, dir));
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
        Path destination = resolve(source, target, file);
        if (!exists(destination)) {
          Files.copy(file, destination, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS);
        }
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
        if (e != null) {
          throw e;
        }
        // Applied last: a read-only directory could not be filled otherwise
        Path destination = resolve(source, target, dir);
        PosixFileAttributeView view = Files.getFileAttributeView(dir, PosixFileAttributeView.class);
        if (view != null) {
          Files.setPosixFilePermissions(destination, view.readAttributes().permissions());
        }
        Files.setLastModifiedTime(destination, Files.getLastModifiedTime(dir));
        return FileVisitResult.CONTINUE;
      }
    });
  }

  /**
   * Deletes a tree, stopping at the first element that can't be deleted.
   */
  public static void delete(Path root) throws IOException {
    if (!exists(root)) {
      return;
    }
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
        Files.delete(file);
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
        if (e != null) {
          throw e;
        }
        Files.delete(dir);
        return FileVisitResult.CONTINUE;
      }
    });
  }

  /**
   * Size and access rights of a tree.
   *
   * @param size      size in bytes
   * @param removable true if the current user is allowed to remove the whole tree
   * @param licenses  names of user license files found in the tree
   */
  public record Summary(long size, boolean removable, List<String> licenses) {
  }

  /**
   * Computes size and access rights of a tree.
   *
   * @throws IOException if an element can't be read
   */
  public static Summary summarize(Path root) throws IOException {
    long[] size = {0};
    // Removing an entry requires write access to its parent, whatever the rights of the entry itself
    boolean[] removable = {Files.isWritable(root.toAbsolutePath().getParent())};
    List<String> licenses = new ArrayList<>();
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
        removable[0] &= Files.isWritable(dir);
        return FileVisitResult.CONTINUE;
      }

      @Override
      public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
        size[0] += attrs.isRegularFile() ? attrs.size() : 0;
        if (!file.equals(root) && PathNames.isLicense(file.getFileName().toString())) {
          licenses.add(relative(root, file));
        }
        return FileVisitResult.CONTINUE;
      }
    });
    return new Summary(size[0], removable[0], licenses);
  }

  private static String relative(Path root, Path path) {
    return root.relativize(path).toString().replace('\\', '/');
  }

  private static Path resolve(Path source, Path target, Path path) {
    return path.equals(source) ? target : target.resolve(source.relativize(path).toString());
  }

  private static String hash(Path file) throws IOException {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
        in.transferTo(OutputStream.nullOutputStream());
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
