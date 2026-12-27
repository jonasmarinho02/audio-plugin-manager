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
import com.owlplug.uninstall.model.InstalledPlugin;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.model.RemovalItem;
import com.owlplug.uninstall.model.Residue;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds what previous uninstallations left behind. Read-only.
 *
 * <p>Only plugins known by OwlPlug are considered: files of unknown origin are never reported as residues.</p>
 */
public class ResidueScanner {

  private static final Logger log = LoggerFactory.getLogger(ResidueScanner.class);
  private static final int LINK_SEARCH_DEPTH = 4;

  private final MacLibrary library;

  public ResidueScanner(MacLibrary library) {
    this.library = library;
  }

  /**
   * Searches for residues.
   *
   * @param known       plugins listed by OwlPlug
   * @param pluginRoots directories explored by plugin scans
   * @param history     previous operations
   */
  public List<Residue> scan(Collection<InstalledPlugin> known, Collection<Path> pluginRoots,
                            Collection<OperationRecord> history) {
    List<Residue> residues = new ArrayList<>();
    for (InstalledPlugin plugin : known) {
      if (!plugin.exists()) {
        residues.add(new Residue(plugin.path(), FileCategory.PLUGIN,
            "Listed by OwlPlug, but the file no longer exists", null, true));
      }
    }
    for (Path root : new HashSet<>(pluginRoots)) {
      findBrokenLinks(root, residues);
    }
    if (library != null) {
      findLeftovers(known, history, residues);
    }
    return residues;
  }

  private static void findBrokenLinks(Path root, List<Residue> residues) {
    if (!Files.isDirectory(root)) {
      return;
    }
    try (Stream<Path> links = Files.find(root, LINK_SEARCH_DEPTH,
        (path, attributes) -> attributes.isSymbolicLink() && !Files.exists(path))) {
      links.forEach(link -> residues.add(new Residue(link, FileCategory.LINK,
          "Link to a missing location. Keep it if the target is on a disconnected drive",
          new RemovalItem(link.getFileName().toString(), link, null, link, FileCategory.LINK, 0, "Broken link",
              List.of()), false)));
    } catch (IOException | UncheckedIOException e) {
      log.warn("Links can't be listed in {}", root, e);
    }
  }

  /** Files named after the bundle identifier of a plugin removed by OwlPlug and not installed anymore. */
  private void findLeftovers(Collection<InstalledPlugin> known, Collection<OperationRecord> history,
                             List<Residue> residues) {
    Set<String> installedIds = new HashSet<>();
    for (InstalledPlugin plugin : known) {
      String id = BundleInspector.inspect(plugin.path()).bundleId();
      if (id != null) {
        installedIds.add(id.toLowerCase(Locale.ROOT));
      }
    }
    Set<String> removedIds = new TreeSet<>();
    for (OperationRecord operation : history) {
      for (OperationItem item : operation.getItems()) {
        if (item.getCategory() == FileCategory.PLUGIN && item.getStatus() == ItemStatus.REMOVED
            && RemovalPlanner.isSpecific(item.getBundleId())
            && !installedIds.contains(item.getBundleId().toLowerCase(Locale.ROOT))) {
          removedIds.add(item.getBundleId());
        }
      }
    }
    for (String id : removedIds) {
      for (Path cache : library.resolve("Caches/" + id)) {
        if (Files.isDirectory(cache) && !Files.isSymbolicLink(cache)) {
          residues.add(new Residue(cache, FileCategory.CACHE, "Cache of a removed plugin",
              new RemovalItem(id, cache, id, cache, FileCategory.CACHE, 0, "Cache of a removed plugin", List.of()),
              false));
        }
      }
      List<Path> toReview = new ArrayList<>(library.resolve("Preferences/" + id + ".plist"));
      toReview.addAll(library.resolve("Application Support/" + id));
      for (Path path : toReview) {
        if (FileTree.exists(path)) {
          residues.add(new Residue(path, FileCategory.SETTINGS,
              "May contain personal settings or data. Review it manually", null, false));
        }
      }
    }
  }
}
