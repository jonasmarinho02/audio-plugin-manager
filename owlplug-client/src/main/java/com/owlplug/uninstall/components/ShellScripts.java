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

import java.nio.file.Path;

/**
 * Builds the commands run with administrator rights. Every command targets a single explicit path.
 */
final class ShellScripts {

  private ShellScripts() {
  }

  /**
   * Renames the original then deletes it, so that it is never left half deleted under its own name.
   * An original replaced by a link since the backup is left untouched.
   */
  static String remove(Path original, Path staged) {
    String source = quote(original);
    String target = quote(staged);
    return "if [ -e " + source + " ] && [ ! -L " + source + " ] && [ ! -e " + target + " ]; then /bin/mv "
        + source + " " + target + " && /bin/rm -rf " + target + "; fi\n";
  }

  /**
   * Copies a backup next to its original location, restores its owner, then gives it its name back.
   */
  static String restore(Path backup, Path staged, Path original, String owner, String group) {
    String target = quote(staged);
    String chown = owner == null || group == null ? ""
        : " && /usr/sbin/chown -R " + quote(owner + ":" + group) + " " + target;
    return "if [ ! -e " + quote(original) + " ] && [ ! -e " + target + " ]; then /bin/mkdir -p "
        + quote(original.getParent()) + " && /bin/cp -Rp " + quote(backup) + " " + target + chown
        + " && /bin/mv " + target + " " + quote(original) + "; fi\n";
  }

  private static String quote(Path path) {
    return quote(path.toString().replace('\\', '/'));
  }

  static String quote(String value) {
    if (value.chars().anyMatch(Character::isISOControl)) {
      throw new IllegalArgumentException("Control characters are not allowed in: " + value);
    }
    return "'" + value.replace("'", "'\\''") + "'";
  }
}
