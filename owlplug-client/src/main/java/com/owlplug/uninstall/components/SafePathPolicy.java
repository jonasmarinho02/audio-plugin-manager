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

import com.owlplug.uninstall.model.FileCategory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Last line of defense before any removal: refuses every path outside the few locations
 * where OwlPlug is allowed to remove files, whatever the plan says.
 */
public class SafePathPolicy {

  private static final Set<String> PLUGIN_EXTENSIONS = Set.of("vst", "vst3", "component", "lv2", "dll", "so");

  private final List<Path> pluginRoots;
  private final MacLibrary library;
  private final Path dataDirectory;

  /**
   * Creates a policy.
   *
   * @param pluginRoots   directories explored by plugin scans
   * @param library       macOS locations, null on other systems
   * @param dataDirectory OwlPlug data directory
   */
  public SafePathPolicy(Collection<Path> pluginRoots, MacLibrary library, Path dataDirectory) {
    this.pluginRoots = pluginRoots.stream().map(Path::normalize).toList();
    this.library = library;
    this.dataDirectory = dataDirectory.toAbsolutePath().normalize();
  }

  /**
   * Checks that a path can be removed or restored.
   *
   * @throws IOException with an explanation for the user if the path is refused
   */
  public void check(Path path, FileCategory category) throws IOException {
    if (!path.isAbsolute() || !path.equals(path.normalize()) || path.getNameCount() < 2) {
      throw refused(path, "the path is not valid");
    }
    if (path.startsWith(dataDirectory) || dataDirectory.startsWith(path)) {
      throw refused(path, "it contains OwlPlug data");
    }
    if (pluginRoots.stream().anyMatch(root -> root.startsWith(path))) {
      throw refused(path, "it is a plugin root directory");
    }
    boolean allowed = switch (category) {
      case PLUGIN -> isInPluginRoot(path) && hasPluginExtension(path);
      case DIRECTORY -> isInPluginRoot(path);
      case LINK -> isInPluginRoot(path) && (Files.isSymbolicLink(path) || !FileTree.exists(path));
      case CACHE -> isInLibrary(path, "Caches", 1);
      // At least <Manufacturer>/<Product>: a whole manufacturer directory is never removed
      case SUPPORT -> isInLibrary(path, "Application Support", 2);
      default -> false;
    };
    if (!allowed) {
      throw refused(path, "it is outside the locations managed by OwlPlug");
    }
  }

  private boolean isInPluginRoot(Path path) {
    return pluginRoots.stream().anyMatch(root -> path.startsWith(root) && !path.equals(root));
  }

  private boolean isInLibrary(Path path, String location, int minimumDepth) throws IOException {
    if (library == null) {
      return false;
    }
    for (Path root : library.resolve(location)) {
      if (path.startsWith(root) && path.getNameCount() - root.getNameCount() >= minimumDepth) {
        // A link on the way would lead to files stored elsewhere
        Path parent = path.getParent();
        return !Files.isSymbolicLink(path)
            && (!Files.exists(parent)
            || parent.toRealPath().equals(root.toRealPath().resolve(root.relativize(parent).toString()).normalize()));
      }
    }
    return false;
  }

  private static boolean hasPluginExtension(Path path) {
    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
    if (name.endsWith(".disabled")) {
      name = name.substring(0, name.length() - ".disabled".length());
    }
    int dot = name.lastIndexOf('.');
    return dot > 0 && PLUGIN_EXTENSIONS.contains(name.substring(dot + 1));
  }

  private static IOException refused(Path path, String reason) {
    return new IOException("Refused for safety: " + reason + " (" + path + ")");
  }
}
