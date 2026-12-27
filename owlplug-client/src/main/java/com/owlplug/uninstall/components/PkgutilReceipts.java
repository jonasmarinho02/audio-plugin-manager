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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reads macOS installer receipts using the read-only queries of the "pkgutil" system tool.
 */
public class PkgutilReceipts implements InstallerReceipts {

  private static final Logger log = LoggerFactory.getLogger(PkgutilReceipts.class);
  private static final int TIMEOUT_SECONDS = 20;

  private final Map<Path, Set<String>> packages = new ConcurrentHashMap<>();
  private final Map<String, Set<Path>> files = new ConcurrentHashMap<>();

  @Override
  public Set<String> packagesOf(Path path) {
    return packages.computeIfAbsent(path, p -> {
      Set<String> ids = new LinkedHashSet<>();
      for (String line : run("--file-info", p.toString())) {
        if (line.startsWith("pkgid:")) {
          ids.add(line.substring("pkgid:".length()).trim());
        }
      }
      return ids;
    });
  }

  @Override
  public Set<Path> filesOf(String packageId) {
    return files.computeIfAbsent(packageId, id -> parseFiles(run("--pkg-info", id), run("--files", id)));
  }

  static Set<Path> parseFiles(List<String> packageInfo, List<String> relativePaths) {
    String volume = "/";
    String location = "";
    for (String line : packageInfo) {
      if (line.startsWith("volume:")) {
        volume = line.substring("volume:".length()).trim();
      } else if (line.startsWith("location:")) {
        location = line.substring("location:".length()).trim();
      }
    }
    Path root = Path.of(volume.isEmpty() ? "/" : volume);
    Path base = root.resolve(location.startsWith("/") ? location.substring(1) : location).normalize();
    Set<Path> result = new HashSet<>();
    for (String relative : relativePaths) {
      if (!relative.isBlank()) {
        result.add(base.resolve(relative).normalize());
      }
    }
    return result;
  }

  private static List<String> run(String... arguments) {
    List<String> command = new ArrayList<>(List.of("/usr/sbin/pkgutil"));
    command.addAll(List.of(arguments));
    Path output = null;
    try {
      // Output goes to a file so that a large list can't block the process
      output = Files.createTempFile("owlplug-pkgutil", ".txt");
      Process process = new ProcessBuilder(command)
          .redirectError(ProcessBuilder.Redirect.DISCARD)
          .redirectOutput(output.toFile())
          .start();
      if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        log.warn("Installer receipts query timed out: {}", command);
        return List.of();
      }
      return process.exitValue() == 0 ? Files.readAllLines(output, StandardCharsets.UTF_8) : List.of();
    } catch (IOException e) {
      log.warn("Installer receipts can't be read: {}", command, e);
      return List.of();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return List.of();
    } finally {
      if (output != null) {
        output.toFile().delete();
      }
    }
  }
}
