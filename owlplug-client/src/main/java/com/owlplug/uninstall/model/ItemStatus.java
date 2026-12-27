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
 * Life cycle of a file during an operation. Values are persisted in the operation journal.
 */
public enum ItemStatus {

  /** Nothing happened yet. */
  PENDING("Pending"),
  /** The backup is complete and verified, the original is untouched. */
  BACKED_UP("Backed up"),
  /** The original is being removed. */
  REMOVING("Removing"),
  REMOVED("Removed"),
  /** The original is damaged or displaced and could not be put back. The backup is valid. */
  INCOMPLETE("Incomplete"),
  /** The original is untouched. */
  FAILED("Not removed"),
  /** The original is untouched. */
  SKIPPED("Skipped"),
  RESTORING("Restoring"),
  RESTORED("Restored");

  private final String text;

  ItemStatus(String text) {
    this.text = text;
  }

  public String getText() {
    return text;
  }

  /**
   * Returns true if a verified backup can be restored.
   */
  public boolean isRestorable() {
    return this == REMOVED || this == INCOMPLETE;
  }
}
