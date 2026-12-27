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

/**
 * How a plugin should be removed.
 */
public enum RemovalMethod {

  DIRECT("Direct removal"),
  DIRECT_WITH_SUPPORT_FILES("Direct removal, with exclusive support files"),
  OFFICIAL_UNINSTALLER("Manufacturer uninstaller recommended"),
  RECORD_ONLY("Obsolete entry, no file to remove"),
  MANUAL("Manual removal required");

  private final String text;

  RemovalMethod(String text) {
    this.text = text;
  }

  public String getText() {
    return text;
  }
}
