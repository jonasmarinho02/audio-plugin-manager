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

import com.owlplug.uninstall.model.FileCategory;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Naming rules used to recognize files that must never be removed automatically.
 */
public final class PathNames {

  private static final Pattern LICENSE = Pattern.compile(
      ".*(licen[sc]e|activation|authori[sz]|serial|ilok|registration).*|.*\\.(lic|key|auth|keyfile|reg)");
  // Legal notices shipped with most software: not user licenses
  private static final Pattern LEGAL_NOTICE = Pattern.compile(
      ".*(licen[sc]e|eula|notice).*\\.(txt|rtf|rtfd|md|html?|pdf)|licen[sc]es?");
  private static final Pattern PRESET = Pattern.compile(
      ".*presets?|.*\\.(vstpreset|aupreset|fxp|fxb|nksf|nksfx|preset)");
  private static final Pattern SAMPLES = Pattern.compile(
      "samples?|.*\\.(wav|aiff?|flac|nki|nkx|nks|ncw|exs|sfz|sf2)");

  private PathNames() {
  }

  /**
   * Returns the protected category of a file, based on each segment of its path below a root directory.
   */
  public static Optional<FileCategory> protectedCategory(Path root, Path file) {
    for (Path segment : root.relativize(file)) {
      String name = segment.toString().toLowerCase(Locale.ROOT);
      if (isLicense(name)) {
        return Optional.of(FileCategory.LICENSE);
      }
      if (PRESET.matcher(name).matches()) {
        return Optional.of(FileCategory.PRESET);
      }
      if (SAMPLES.matcher(name).matches()) {
        return Optional.of(FileCategory.SAMPLES);
      }
    }
    return Optional.empty();
  }

  /**
   * Returns true if the file name designates a user license or an activation, legal notices excluded.
   */
  public static boolean isLicense(String fileName) {
    String name = fileName.toLowerCase(Locale.ROOT);
    return LICENSE.matcher(name).matches() && !LEGAL_NOTICE.matcher(name).matches();
  }

  /**
   * Returns true if a metadata value (manufacturer, bundle identifier...) can be used as a single path segment.
   */
  public static boolean isSafe(String segment) {
    return segment != null && !segment.isBlank() && !segment.startsWith(".")
        && !segment.matches(".*[/\\\\:*?\"<>|\\p{Cntrl}].*");
  }
}
