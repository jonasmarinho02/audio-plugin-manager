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

package com.owlplug.uninstall;

import com.owlplug.plugin.model.PluginFormat;
import com.owlplug.uninstall.components.MacLibrary;
import com.owlplug.uninstall.model.InstalledPlugin;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Creates synthetic plugins and macOS locations in a temporary directory. Real plugins are never used.
 */
public final class TestPlugins {

  public static final int ARM64 = 0x0100000C;
  public static final int X64 = 0x01000007;

  private final Path root;

  public TestPlugins(Path root) {
    this.root = root;
  }

  public Path library() {
    return root.resolve("Library");
  }

  public Path pluginRoot() {
    return library().resolve("Audio/Plug-Ins");
  }

  public Path applications() {
    return root.resolve("Applications");
  }

  public MacLibrary macLibrary() {
    return new MacLibrary(List.of(library()), List.of(applications()));
  }

  /** Creates a macOS bundle, with a binary loading the given libraries. */
  public Path bundle(String location, String bundleId, String... libraries) throws IOException {
    Path bundle = pluginRoot().resolve(location);
    write(bundle.resolve("Contents/Info.plist"), """
        <?xml version="1.0" encoding="UTF-8"?>
        <plist version="1.0"><dict>
        <key>CFBundleIdentifier</key><string>%s</string>
        <key>CFBundleExecutable</key><string>Main</string>
        </dict></plist>
        """.formatted(bundleId));
    Path binary = bundle.resolve("Contents/MacOS/Main");
    Files.createDirectories(binary.getParent());
    Files.write(binary, fat(machO(ARM64, libraries), machO(X64, libraries)));
    write(bundle.resolve("Contents/Resources/image.txt"), "image");
    return bundle;
  }

  public static void write(Path file, String content) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }

  public static InstalledPlugin installed(Path path, String name, String manufacturer) {
    String file = path.getFileName().toString();
    PluginFormat format = file.endsWith(".component") ? PluginFormat.AU
        : file.endsWith(".vst3") ? PluginFormat.VST3 : PluginFormat.VST2;
    return new InstalledPlugin(name, manufacturer, format, path, 1);
  }

  /** 64-bit Mach-O header followed by one LC_LOAD_DYLIB command per library. */
  public static byte[] machO(int cpuType, String... libraries) {
    ByteBuffer commands = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
    for (String library : libraries) {
      byte[] name = library.getBytes(StandardCharsets.UTF_8);
      int size = (24 + name.length + 8) / 8 * 8;
      int start = commands.position();
      commands.putInt(0xC).putInt(size).putInt(24).putInt(0).putInt(0).putInt(0).put(name);
      commands.position(start + size);
    }
    ByteBuffer binary = ByteBuffer.allocate(32 + commands.position() + 64).order(ByteOrder.LITTLE_ENDIAN);
    binary.putInt(0xFEEDFACF).putInt(cpuType).putInt(0).putInt(8).putInt(libraries.length)
        .putInt(commands.position()).putInt(0).putInt(0).put(commands.flip());
    return binary.array();
  }

  public static byte[] fat(byte[]... slices) {
    int position = 8 + 20 * slices.length;
    int size = position;
    for (byte[] slice : slices) {
      size += slice.length;
    }
    ByteBuffer binary = ByteBuffer.allocate(size);
    binary.putInt(0xCAFEBABE).putInt(slices.length);
    for (byte[] slice : slices) {
      binary.putInt(ByteBuffer.wrap(slice).order(ByteOrder.LITTLE_ENDIAN).getInt(4)).putInt(0)
          .putInt(position).putInt(slice.length).putInt(0);
      position += slice.length;
    }
    for (byte[] slice : slices) {
      binary.put(slice);
    }
    return binary.array();
  }
}
