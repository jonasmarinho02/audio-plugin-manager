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

package com.owlplug.uninstall.model;

import java.nio.file.Path;

/**
 * Something left behind by a previous uninstallation.
 *
 * @param path        location
 * @param category    nature of the residue
 * @param explanation why it is considered a residue
 * @param removal     removal to run, null if the residue must only be reviewed by the user
 * @param staleRecord true if the residue is an OwlPlug entry without file
 */
public record Residue(Path path, FileCategory category, String explanation, RemovalItem removal,
                      boolean staleRecord) {

  public boolean isRemovable() {
    return removal != null || staleRecord;
  }
}
