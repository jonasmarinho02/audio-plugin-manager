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

import com.dd.plist.NSArray;
import com.dd.plist.NSDictionary;
import com.dd.plist.NSObject;
import com.dd.plist.PropertyListParser;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.owlplug.plugin.model.BinaryArchitecture;
import com.owlplug.uninstall.components.BinaryInspector.BinaryInfo;
import com.owlplug.uninstall.model.BundleInfo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads plugin metadata from its files: bundle identifier, manufacturer, architecture and loaded libraries.
 */
public final class BundleInspector {

  private static final Logger log = LoggerFactory.getLogger(BundleInspector.class);

  private static final JsonMapper JSON = JsonMapper.builder()
      .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
      .enable(JsonParser.Feature.ALLOW_COMMENTS)
      .build();

  private BundleInspector() {
  }

  /**
   * Inspects a plugin file or bundle. Unreadable or malformed content is ignored.
   *
   * @param plugin plugin file or bundle
   * @return known metadata, never null
   */
  public static BundleInfo inspect(Path plugin) {
    if (!Files.exists(plugin)) {
      return BundleInfo.EMPTY;
    }
    NSDictionary plist = readPlist(plugin.resolve("Contents/Info.plist"));
    String bundleId = text(plist, "CFBundleIdentifier");

    Set<BinaryArchitecture> architectures = EnumSet.noneOf(BinaryArchitecture.class);
    Set<String> libraries = new TreeSet<>();
    for (Path binary : findBinaries(plugin, text(plist, "CFBundleExecutable"))) {
      try {
        BinaryInfo info = BinaryInspector.inspect(binary);
        architectures.addAll(info.architectures());
        libraries.addAll(resolveLibraries(plugin, binary, info));
      } catch (IOException | InvalidPathException e) {
        log.debug("Plugin binary can't be read: {}", binary, e);
      }
    }
    return new BundleInfo(bundleId, readManufacturer(plugin, plist, bundleId), merge(architectures), libraries);
  }

  private static BinaryArchitecture merge(Set<BinaryArchitecture> architectures) {
    boolean arm = architectures.contains(BinaryArchitecture.ARM64);
    boolean intel = architectures.contains(BinaryArchitecture.X64);
    if (arm && intel) {
      return BinaryArchitecture.UNIVERSAL;
    }
    // Enum order goes from the most to the least capable architecture
    return architectures.stream().findFirst().orElse(BinaryArchitecture.UNKNOWN);
  }

  /**
   * Main binaries of a plugin: the file itself, or the executables at the locations defined by bundle formats.
   */
  private static List<Path> findBinaries(Path plugin, String executableName) {
    if (Files.isRegularFile(plugin)) {
      return List.of(plugin);
    }
    if (executableName != null) {
      Path executable = plugin.resolve("Contents/MacOS").resolve(executableName).normalize();
      if (executable.startsWith(plugin) && Files.isRegularFile(executable)) {
        return List.of(executable);
      }
    }
    // macOS: Contents/MacOS, VST3 on Windows and Linux: Contents/<arch>-<os>, LV2: bundle root
    Path root = Files.isDirectory(plugin.resolve("Contents")) ? plugin.resolve("Contents") : plugin;
    int depth = root.equals(plugin) ? 1 : 2;
    try (Stream<Path> files = Files.walk(root, depth)) {
      return files.filter(Files::isRegularFile)
          .filter(file -> {
            String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
            return file.getParent().endsWith("MacOS") || name.endsWith(".vst3") || name.endsWith(".so")
                || name.endsWith(".dll") || name.endsWith(".dylib");
          })
          .toList();
    } catch (IOException | UncheckedIOException e) {
      log.debug("Plugin content can't be listed: {}", plugin, e);
      return List.of();
    }
  }

  /**
   * Resolves loaded libraries located outside the bundle. System libraries are ignored, and
   * libraries that can't be located are returned with their unresolved name.
   */
  private static Set<String> resolveLibraries(Path plugin, Path binary, BinaryInfo info) {
    Set<String> resolved = new TreeSet<>();
    for (String library : info.libraries()) {
      if (library.startsWith("/usr/lib/") || library.startsWith("/System/")) {
        continue;
      }
      String location;
      if (library.startsWith("@rpath/")) {
        String relative = library.substring("@rpath/".length());
        location = info.runPaths().stream()
            .map(runPath -> expand(runPath, binary) + "/" + relative)
            .filter(candidate -> Files.exists(Path.of(candidate)))
            .findFirst().orElse(library);
      } else {
        location = expand(library, binary);
      }
      boolean unresolved = location.startsWith("@");
      if (unresolved || !Path.of(location).normalize().startsWith(plugin)) {
        resolved.add(unresolved ? location : componentRoot(Path.of(location).normalize()));
      }
    }
    return resolved;
  }

  private static String expand(String path, Path binary) {
    return path.startsWith("@loader_path") ? binary.getParent() + path.substring("@loader_path".length()) : path;
  }

  /** Reports "X.framework" rather than the library inside it. */
  private static String componentRoot(Path library) {
    for (Path current = library; current != null; current = current.getParent()) {
      if (current.getFileName() != null && current.getFileName().toString().endsWith(".framework")) {
        return current.toString();
      }
    }
    return library.toString();
  }

  /**
   * Finds the manufacturer, from the most to the least explicit source: Audio Unit registration
   * ("Manufacturer: Plugin"), VST3 module description, then second segment of the bundle identifier.
   */
  private static String readManufacturer(Path plugin, NSDictionary plist, String bundleId) {
    if (plist != null && plist.objectForKey("AudioComponents") instanceof NSArray components
        && components.count() > 0 && components.objectAtIndex(0) instanceof NSDictionary component) {
      String name = text(component, "name");
      if (name != null && name.indexOf(':') > 0) {
        return name.substring(0, name.indexOf(':')).trim();
      }
    }
    for (String location : List.of("Contents/Resources/moduleinfo.json", "Contents/moduleinfo.json")) {
      Path moduleInfo = plugin.resolve(location);
      if (Files.isRegularFile(moduleInfo)) {
        try {
          JsonNode vendor = JSON.readTree(moduleInfo.toFile()).path("Factory Info").path("Vendor");
          if (!vendor.asText().isBlank()) {
            return vendor.asText().trim();
          }
        } catch (IOException e) {
          log.debug("VST3 module description can't be read: {}", moduleInfo, e);
        }
      }
    }
    if (bundleId != null) {
      String[] segments = bundleId.split("\\.");
      if (segments.length >= 3 && !segments[1].isBlank() && !segments[1].equalsIgnoreCase("yourcompany")) {
        return segments[1].substring(0, 1).toUpperCase(Locale.ROOT) + segments[1].substring(1);
      }
    }
    return null;
  }

  private static NSDictionary readPlist(Path plist) {
    if (!Files.isRegularFile(plist)) {
      return null;
    }
    try {
      return PropertyListParser.parse(plist.toFile()) instanceof NSDictionary dictionary ? dictionary : null;
    } catch (Exception e) {
      // The parser throws many unrelated exception types on malformed files
      log.debug("Property list can't be read: {}", plist, e);
      return null;
    }
  }

  private static String text(NSDictionary dictionary, String key) {
    NSObject value = dictionary == null ? null : dictionary.objectForKey(key);
    return value == null || value.toString().isBlank() ? null : value.toString().trim();
  }
}
