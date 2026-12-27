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
import java.util.List;

/**
 * A file or directory that will be backed up then removed.
 *
 * @param owner            name of the plugin (or residue) the item belongs to
 * @param ownerPath        path of the owning plugin
 * @param bundleId         bundle identifier of the owning plugin, may be null
 * @param path             path to remove
 * @param category         nature of the item
 * @param size             size in bytes
 * @param reason           evidence justifying the removal
 * @param onlyAfterRemoved plugins that must be gone before this item can be removed
 */
public record RemovalItem(String owner, Path ownerPath, String bundleId, Path path, FileCategory category,
                          long size, String reason, List<Path> onlyAfterRemoved) {
}
