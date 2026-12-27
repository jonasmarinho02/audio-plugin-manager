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
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Relies on the standard macOS authorization dialog. OwlPlug never sees the password.
 */
public class MacPrivilegedShell implements PrivilegedShell {

  private static final int TIMEOUT_MINUTES = 15;

  @Override
  public boolean isAvailable() {
    return true;
  }

  @Override
  public void run(String script, String prompt) throws IOException {
    // The script is passed as an argument: nothing is written to a file that could be altered before running as root
    Process process = new ProcessBuilder(command(script, prompt)).redirectErrorStream(true).start();
    process.getOutputStream().close();
    try {
      if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
        process.destroyForcibly();
        throw new IOException("The administrator operation timed out");
      }
      if (process.exitValue() != 0) {
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        throw new IOException(output.contains("-128") ? "Administrator authorization was cancelled" : output);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted while waiting for the administrator operation", e);
    }
  }

  static List<String> command(String script, String prompt) {
    return List.of("/usr/bin/osascript",
        "-e", "on run argv",
        "-e", "do shell script (item 1 of argv) with prompt (item 2 of argv) with administrator privileges",
        "-e", "end run",
        script, prompt);
  }
}
