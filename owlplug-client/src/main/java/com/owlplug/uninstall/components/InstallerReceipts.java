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
import java.util.Set;

/**
 * Records kept by the operating system about files written by installers.
 */
public interface InstallerReceipts {

  /** Implementation for systems without installer records. */
  InstallerReceipts NONE = new InstallerReceipts() {
    @Override
    public Set<String> packagesOf(Path path) {
      return Set.of();
    }

    @Override
    public Set<Path> filesOf(String packageId) {
      return Set.of();
    }
  };

  /**
   * Returns identifiers of the packages that installed the given path.
   */
  Set<String> packagesOf(Path path);

  /**
   * Returns every path (files and directories) installed by a package.
   */
  Set<Path> filesOf(String packageId);
}
