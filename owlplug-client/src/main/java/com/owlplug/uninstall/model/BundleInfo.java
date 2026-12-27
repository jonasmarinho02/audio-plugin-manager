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

import com.owlplug.plugin.model.BinaryArchitecture;
import java.util.Set;

/**
 * Metadata read from plugin files, without loading the plugin.
 *
 * @param bundleId     bundle identifier, may be null
 * @param manufacturer manufacturer name, may be null
 * @param architecture architecture of the plugin binaries
 * @param libraries    libraries loaded from outside the bundle, system libraries excluded
 */
public record BundleInfo(String bundleId, String manufacturer, BinaryArchitecture architecture,
                         Set<String> libraries) {

  public static final BundleInfo EMPTY = new BundleInfo(null, null, BinaryArchitecture.UNKNOWN, Set.of());
}
