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

import java.io.IOException;

/**
 * Runs shell commands with administrator rights, after the user approved them in a system dialog.
 */
public interface PrivilegedShell {

  /** Implementation for systems where OwlPlug can't ask for administrator rights. */
  PrivilegedShell NONE = new PrivilegedShell() {
    @Override
    public boolean isAvailable() {
      return false;
    }

    @Override
    public void run(String script, String prompt) throws IOException {
      throw new IOException("Administrator rights can't be requested on this system");
    }
  };

  boolean isAvailable();

  /**
   * Runs a script and waits for its completion.
   *
   * @param script shell script
   * @param prompt explanation displayed to the user
   * @throws IOException if the user refused or if the script could not be started
   */
  void run(String script, String prompt) throws IOException;
}
