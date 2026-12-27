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

package com.owlplug.plugin.model;

/**
 * Processor architectures supported by a plugin binary.
 */
public enum BinaryArchitecture {

  UNIVERSAL("Universal"),
  ARM64("Apple Silicon / ARM64"),
  X64("Intel 64-bit"),
  X32("Intel 32-bit"),
  UNKNOWN("Unknown");

  private final String text;

  BinaryArchitecture(String text) {
    this.text = text;
  }

  public String getText() {
    return text;
  }
}
