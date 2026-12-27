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
 * Everything that would happen to a single plugin during a removal.
 *
 * @param plugin              the plugin
 * @param method              how the plugin should be removed
 * @param removals            files that will be removed
 * @param preserved           related files that will be kept
 * @param dependencies        external libraries loaded by the plugin
 * @param risks               warnings to review before confirming
 * @param reviewRequired      true if the plugin must be explicitly accepted by the user
 * @param officialUninstaller manufacturer tool able to uninstall the plugin, may be null
 * @param adminRequired       true if some files can't be removed with the current user rights
 */
public record PluginPlan(InstalledPlugin plugin, RemovalMethod method, List<RemovalItem> removals,
                         List<PreservedFile> preserved, List<SharedDependency> dependencies, List<String> risks,
                         boolean reviewRequired, Path officialUninstaller, boolean adminRequired) {

  public long size() {
    return removals.stream().mapToLong(RemovalItem::size).sum();
  }
}
