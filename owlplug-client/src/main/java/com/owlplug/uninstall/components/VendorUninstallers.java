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
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Finds uninstallers provided by manufacturers.
 */
public class VendorUninstallers {

  /** Manufacturers whose own application installs and removes their products. */
  private static final Map<String, String> MANAGERS = Map.of(
      "nativeinstruments", "Native Access.app",
      "waves", "Waves Central.app",
      "izotope", "iZotope Product Portal.app",
      "arturia", "Arturia Software Center.app",
      "pluginalliance", "Plugin Alliance Installation Manager.app");

  private final MacLibrary library;

  public VendorUninstallers(MacLibrary library) {
    this.library = library;
  }

  /**
   * Finds an installed tool able to uninstall a plugin.
   *
   * @param name         plugin name
   * @param manufacturer manufacturer name, may be null
   * @return the application or script to run
   */
  public Optional<Path> find(String name, String manufacturer) {
    String vendor = normalize(manufacturer);
    String manager = MANAGERS.get(vendor);
    if (manager != null) {
      Optional<Path> application = library.applications().stream()
          .flatMap(root -> Stream.of(root.resolve(manager), root.resolve(manufacturer).resolve(manager)))
          .filter(Files::exists).findFirst();
      if (application.isPresent()) {
        return application;
      }
    }

    List<Path> directories = new ArrayList<>(library.applications());
    if (PathNames.isSafe(manufacturer)) {
      library.applications().forEach(root -> directories.add(root.resolve(manufacturer)));
      library.resolve("Application Support").forEach(root -> directories.add(root.resolve(manufacturer)));
    }
    String product = normalize(name);
    for (Path directory : directories) {
      if (!Files.isDirectory(directory)) {
        continue;
      }
      try (Stream<Path> files = Files.list(directory)) {
        Optional<Path> uninstaller = files.filter(file -> {
          String fileName = normalize(file.getFileName().toString());
          // The name must designate this product: another product of the same manufacturer is not enough
          return fileName.contains("uninstall") && product.length() >= 3 && fileName.contains(product);
        }).findFirst();
        if (uninstaller.isPresent()) {
          return uninstaller;
        }
      } catch (IOException | UncheckedIOException e) {
        // Unreadable directory: no uninstaller can be offered from there
        continue;
      }
    }
    return Optional.empty();
  }

  private static String normalize(String text) {
    return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
  }
}
