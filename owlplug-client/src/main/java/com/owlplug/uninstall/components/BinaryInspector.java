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

import com.owlplug.plugin.model.BinaryArchitecture;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Reads the headers of executable files (Mach-O, PE and ELF) without loading them.
 */
public final class BinaryInspector {

  private static final int FAT_MAGIC = 0xCAFEBABE;
  private static final int FAT_MAGIC_64 = 0xCAFEBABF;
  // Mach-O magics once read as big endian: Apple platforms only use little endian binaries
  private static final int MACHO_64 = 0xCFFAEDFE;
  private static final int MACHO_32 = 0xCEFAEDFE;
  private static final int ELF_MAGIC = 0x7F454C46;

  private static final int LC_LOAD_DYLIB = 0xC;
  private static final int LC_LAZY_LOAD_DYLIB = 0x20;
  private static final int LC_LOAD_WEAK_DYLIB = 0x80000018;
  private static final int LC_REEXPORT_DYLIB = 0x8000001F;
  private static final int LC_RPATH = 0x8000001C;

  // Java class files share the fat binary magic, followed by a version greater than this limit
  private static final int MAX_FAT_SLICES = 20;
  private static final int MAX_COMMANDS_SIZE = 4 * 1024 * 1024;

  private BinaryInspector() {
  }

  /**
   * Content of a binary header.
   *
   * @param architectures architectures found in the file, empty if it is not a known binary
   * @param libraries     Mach-O install names of loaded libraries
   * @param runPaths      Mach-O directories used to resolve "@rpath"
   */
  public record BinaryInfo(Set<BinaryArchitecture> architectures, Set<String> libraries, Set<String> runPaths) {
  }

  /**
   * Reads a binary header.
   *
   * @param file file to read
   * @return header content, empty if the file is not a known or valid binary
   * @throws IOException if the file can't be read
   */
  public static BinaryInfo inspect(Path file) throws IOException {
    BinaryInfo info = new BinaryInfo(EnumSet.noneOf(BinaryArchitecture.class), new LinkedHashSet<>(),
        new LinkedHashSet<>());
    try (FileChannel channel = FileChannel.open(file)) {
      if (channel.size() < 64) {
        return info;
      }
      int magic = read(channel, 0, 4, ByteOrder.BIG_ENDIAN).getInt();
      if (magic == FAT_MAGIC || magic == FAT_MAGIC_64) {
        readFat(channel, magic == FAT_MAGIC_64, info);
      } else if (magic == MACHO_64 || magic == MACHO_32) {
        readMachO(channel, 0, info);
      } else if (magic == ELF_MAGIC) {
        add(info, switch (read(channel, 18, 2, ByteOrder.LITTLE_ENDIAN).getShort() & 0xFFFF) {
          case 62 -> BinaryArchitecture.X64;
          case 3 -> BinaryArchitecture.X32;
          case 183 -> BinaryArchitecture.ARM64;
          default -> null;
        });
      } else if (magic >>> 16 == 0x4D5A) {
        readPe(channel, info);
      }
    } catch (EOFException | IllegalArgumentException | IndexOutOfBoundsException e) {
      // Truncated or malformed file: keep what has been read so far
      return info;
    }
    return info;
  }

  private static void readFat(FileChannel channel, boolean wide, BinaryInfo info) throws IOException {
    int count = read(channel, 4, 4, ByteOrder.BIG_ENDIAN).getInt();
    if (count < 1 || count > MAX_FAT_SLICES) {
      return;
    }
    int entrySize = wide ? 32 : 20;
    ByteBuffer entries = read(channel, 8, count * entrySize, ByteOrder.BIG_ENDIAN);
    for (int i = 0; i < count; i++) {
      int offsetPosition = i * entrySize + 8;
      readMachO(channel, wide ? entries.getLong(offsetPosition)
          : Integer.toUnsignedLong(entries.getInt(offsetPosition)), info);
    }
  }

  private static void readMachO(FileChannel channel, long start, BinaryInfo info) throws IOException {
    ByteBuffer header = read(channel, start, 28, ByteOrder.LITTLE_ENDIAN);
    boolean wide = Integer.reverseBytes(header.getInt(0)) == MACHO_64;
    add(info, switch (header.getInt(4)) {
      case 0x0100000C -> BinaryArchitecture.ARM64;
      case 0x01000007 -> BinaryArchitecture.X64;
      case 7 -> BinaryArchitecture.X32;
      default -> null;
    });

    int commandCount = header.getInt(16);
    int commandsSize = header.getInt(20);
    if (commandsSize <= 0 || commandsSize > MAX_COMMANDS_SIZE) {
      return;
    }
    ByteBuffer commands = read(channel, start + (wide ? 32 : 28), commandsSize, ByteOrder.LITTLE_ENDIAN);
    int position = 0;
    for (int i = 0; i < commandCount; i++) {
      int command = commands.getInt(position);
      int size = commands.getInt(position + 4);
      if (size < 8) {
        return;
      }
      switch (command) {
        case LC_LOAD_DYLIB, LC_LAZY_LOAD_DYLIB, LC_LOAD_WEAK_DYLIB, LC_REEXPORT_DYLIB ->
            info.libraries().add(readString(commands, position, size));
        case LC_RPATH -> info.runPaths().add(readString(commands, position, size));
        default -> {
          // Other commands are not related to dependencies
        }
      }
      position += size;
    }
  }

  /** Reads the string stored at the offset given by the third field of a load command. */
  private static String readString(ByteBuffer commands, int position, int size) {
    int start = position + commands.getInt(position + 8);
    int end = start;
    while (end < position + size && commands.get(end) != 0) {
      end++;
    }
    byte[] bytes = new byte[end - start];
    commands.get(start, bytes);
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static void readPe(FileChannel channel, BinaryInfo info) throws IOException {
    int peOffset = read(channel, 0x3C, 4, ByteOrder.LITTLE_ENDIAN).getInt();
    ByteBuffer header = read(channel, peOffset, 6, ByteOrder.LITTLE_ENDIAN);
    if (header.getInt(0) != 0x00004550) {
      return;
    }
    add(info, switch (header.getShort(4) & 0xFFFF) {
      case 0x8664 -> BinaryArchitecture.X64;
      case 0x14C -> BinaryArchitecture.X32;
      case 0xAA64 -> BinaryArchitecture.ARM64;
      default -> null;
    });
  }

  private static void add(BinaryInfo info, BinaryArchitecture architecture) {
    if (architecture != null) {
      info.architectures().add(architecture);
    }
  }

  private static ByteBuffer read(FileChannel channel, long position, int size, ByteOrder order) throws IOException {
    ByteBuffer buffer = ByteBuffer.allocate(size).order(order);
    while (buffer.hasRemaining()) {
      if (channel.read(buffer, position + buffer.position()) < 0) {
        throw new EOFException();
      }
    }
    return buffer.flip();
  }
}
