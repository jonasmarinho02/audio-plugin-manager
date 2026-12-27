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

import java.nio.file.Path;
import java.util.List;

/**
 * Well-known macOS locations where plugin installers store files.
 *
 * @param roots        "Library" directories (system then user)
 * @param applications "Applications" directories
 */
public record MacLibrary(List<Path> roots, List<Path> applications) {

  /**
   * Returns locations of the current user.
   */
  public static MacLibrary ofCurrentUser() {
    Path home = Path.of(System.getProperty("user.home"));
    return new MacLibrary(List.of(Path.of("/Library"), home.resolve("Library")),
        List.of(Path.of("/Applications"), home.resolve("Applications")));
  }

  public List<Path> resolve(String location) {
    return roots.stream().map(root -> root.resolve(location)).toList();
  }
}
