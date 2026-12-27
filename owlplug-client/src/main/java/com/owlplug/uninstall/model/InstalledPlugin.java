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

import com.owlplug.plugin.model.PluginFormat;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * Inventory entry used to plan removals.
 *
 * @param name           plugin name
 * @param manufacturer   manufacturer name, may be null
 * @param format         plugin format
 * @param path           plugin file or bundle
 * @param componentCount number of plugins provided by the file (shell plugins)
 */
public record InstalledPlugin(String name, String manufacturer, PluginFormat format, Path path,
                              int componentCount) {

  /**
   * Returns true if the plugin file (or the link to it) is on disk.
   */
  public boolean exists() {
    return Files.exists(path, LinkOption.NOFOLLOW_LINKS);
  }

  public String displayName() {
    return name + (format == null ? "" : " (" + format.getName() + ")");
  }
}
