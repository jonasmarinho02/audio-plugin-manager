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

import com.owlplug.uninstall.model.BundleInfo;
import com.owlplug.uninstall.model.FileCategory;
import com.owlplug.uninstall.model.InstalledPlugin;
import com.owlplug.uninstall.model.PluginPlan;
import com.owlplug.uninstall.model.PreservedFile;
import com.owlplug.uninstall.model.RemovalItem;
import com.owlplug.uninstall.model.RemovalMethod;
import com.owlplug.uninstall.model.SharedDependency;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Determines what can be removed with a set of plugins, and what must be kept. Read-only.
 *
 * <p>Outside the plugin itself, a file is only removed if its exclusive ownership is proven, by one of:</p>
 * <ul>
 *   <li>a cache directory named exactly after the bundle identifier, used by no remaining plugin;</li>
 *   <li>a product directory whose whole content is listed by the installer receipt of the removed plugins.</li>
 * </ul>
 * <p>Everything else found is reported as preserved. An instance caches file metadata: use a new one for each
 * user request.</p>
 */
public class RemovalPlanner {

  private static final Logger log = LoggerFactory.getLogger(RemovalPlanner.class);

  private final MacLibrary library;
  private final InstallerReceipts receipts;
  private final VendorUninstallers uninstallers;
  private final Map<Path, BundleInfo> bundles = new HashMap<>();

  /**
   * Creates a planner.
   *
   * @param library  macOS locations, null on systems where related files can't be identified
   * @param receipts installer records
   */
  public RemovalPlanner(MacLibrary library, InstallerReceipts receipts) {
    this.library = library;
    this.receipts = receipts;
    this.uninstallers = library == null ? null : new VendorUninstallers(library);
  }

  /**
   * Plans the removal of a set of plugins.
   *
   * @param selected  plugins to remove
   * @param installed all known plugins, including selected ones
   * @return one plan for each selected plugin
   */
  public synchronized List<PluginPlan> plan(Collection<InstalledPlugin> selected,
                                            Collection<InstalledPlugin> installed) {
    Set<Path> removedPaths = new HashSet<>();
    selected.forEach(p -> removedPaths.add(p.path()));
    List<InstalledPlugin> remaining = installed.stream()
        .filter(p -> !removedPaths.contains(p.path()) && p.exists()).toList();

    List<PluginPlan> plans = new ArrayList<>();
    // The same file can be reached through several links, and the same support files by several formats
    Set<Path> planned = new HashSet<>();
    for (InstalledPlugin plugin : new LinkedHashSet<>(selected)) {
      plans.add(planPlugin(plugin, List.copyOf(selected), remaining, planned));
    }
    return plans;
  }

  private PluginPlan planPlugin(InstalledPlugin plugin, List<InstalledPlugin> selected,
                                List<InstalledPlugin> remaining, Set<Path> planned) {
    List<RemovalItem> removals = new ArrayList<>();
    List<PreservedFile> preserved = new ArrayList<>();
    List<String> risks = new ArrayList<>();
    Path path = plugin.path();

    if (!plugin.exists()) {
      risks.add("The file no longer exists. Only the OwlPlug entry will be removed. "
          + "If it is stored on a disconnected drive, it will be listed again by the next scan.");
      return new PluginPlan(plugin, RemovalMethod.RECORD_ONLY, removals, preserved, List.of(), risks, false, null,
          false);
    }

    boolean link = Files.isSymbolicLink(path);
    FileTree.Summary summary;
    try {
      summary = link ? new FileTree.Summary(0, Files.isWritable(path.getParent()), List.of())
          : FileTree.summarize(path);
    } catch (IOException | UncheckedIOException e) {
      log.warn("Plugin content can't be read: {}", path, e);
      risks.add("Some files can't be read, so no backup can be created. The plugin must be removed manually.");
      return new PluginPlan(plugin, RemovalMethod.MANUAL, removals, preserved, List.of(), risks, true, null, true);
    }

    BundleInfo info = inspect(path);
    if (planned.add(locationOf(path))) {
      removals.add(new RemovalItem(plugin.displayName(), path, info.bundleId(), path, FileCategory.PLUGIN,
          summary.size(), link ? "Link to the plugin. Its target is preserved" : "Plugin file", List.of()));
    } else {
      risks.add("This entry leads to the same file as another selected plugin. It is removed only once.");
    }

    boolean reviewRequired = false;
    if (link) {
      preserved.add(new PreservedFile(realPath(path), FileCategory.SHARED, "Target of the removed link"));
    }
    if (plugin.componentCount() > 1) {
      risks.add("This file contains " + plugin.componentCount() + " plugins. All of them will be removed.");
    }
    if (!summary.licenses().isEmpty()) {
      reviewRequired = true;
      risks.add("The plugin contains license files, which will be moved to the backup: "
          + String.join(", ", summary.licenses()));
    }
    if (path.getFileName().toString().toLowerCase().endsWith(".dll") && plugin.manufacturer() == null) {
      risks.add("This library could not be identified as a plugin. It may be used by another program.");
    }

    List<String> dependents = remaining.stream().filter(p -> dependsOn(p, path)).map(InstalledPlugin::displayName)
        .toList();
    if (!dependents.isEmpty()) {
      reviewRequired = true;
      risks.add("Other installed plugins use this one and may stop working: " + String.join(", ", dependents));
    }

    if (library != null && !link) {
      planCaches(plugin, info, selected, remaining, planned, removals, preserved);
      planInstalledFiles(plugin, info, selected, remaining, planned, removals, preserved, risks);
      findRelatedFiles(plugin, info, removals, preserved);
    }

    Path uninstaller = library == null ? null
        : uninstallers.find(plugin.name(), manufacturerOf(plugin, info)).orElse(null);
    if (uninstaller != null) {
      reviewRequired = true;
      risks.add("The manufacturer provides its own uninstaller: " + uninstaller.getFileName()
          + ". It should be preferred to direct removal.");
    }

    boolean adminRequired = !summary.removable();
    for (RemovalItem item : removals.subList(Math.min(1, removals.size()), removals.size())) {
      adminRequired |= !isRemovable(item.path());
    }
    RemovalMethod method = uninstaller != null ? RemovalMethod.OFFICIAL_UNINSTALLER
        : removals.size() > 1 ? RemovalMethod.DIRECT_WITH_SUPPORT_FILES : RemovalMethod.DIRECT;
    return new PluginPlan(plugin, method, removals, preserved, findDependencies(info, remaining), risks,
        reviewRequired, uninstaller, adminRequired);
  }

  /** Cache directories are recreated by plugins when needed, and named after the bundle identifier. */
  private void planCaches(InstalledPlugin plugin, BundleInfo info, List<InstalledPlugin> selected,
                          List<InstalledPlugin> remaining, Set<Path> planned, List<RemovalItem> removals,
                          List<PreservedFile> preserved) {
    if (!isSpecific(info.bundleId())) {
      return;
    }
    for (Path cache : library.resolve("Caches/" + info.bundleId())) {
      if (!Files.isDirectory(cache) || Files.isSymbolicLink(cache)) {
        continue;
      }
      List<String> users = remaining.stream().filter(p -> sameBundle(inspect(p.path()), info))
          .map(InstalledPlugin::displayName).toList();
      if (!users.isEmpty()) {
        preserved.add(new PreservedFile(cache, FileCategory.CACHE, "Also used by " + String.join(", ", users)));
      } else if (planned.add(cache)) {
        List<Path> owners = selected.stream().filter(p -> sameBundle(inspect(p.path()), info))
            .map(InstalledPlugin::path).toList();
        removals.add(new RemovalItem(plugin.displayName(), plugin.path(), info.bundleId(), cache, FileCategory.CACHE,
            sizeOf(cache), "Cache named after the bundle identifier " + info.bundleId(), owners));
      }
    }
  }

  /** Files written by the installer packages of the plugin. */
  private void planInstalledFiles(InstalledPlugin plugin, BundleInfo info, List<InstalledPlugin> selected,
                                  List<InstalledPlugin> remaining, Set<Path> planned, List<RemovalItem> removals,
                                  List<PreservedFile> preserved, List<String> risks) {
    Set<String> packages = receipts.packagesOf(realPath(plugin.path()));
    if (packages.isEmpty()) {
      return;
    }
    Set<Path> installedFiles = new HashSet<>();
    packages.forEach(id -> installedFiles.addAll(receipts.filesOf(id)));

    List<String> users = remaining.stream().filter(p -> installedFiles.contains(realPath(p.path())))
        .map(InstalledPlugin::displayName).toList();
    Optional<Path> application = installedFiles.stream()
        .filter(f -> f.toString().endsWith(".app") && Files.isDirectory(f)).findFirst();

    Set<Path> products = new TreeSet<>();
    Set<Path> systemComponents = new TreeSet<>();
    for (Path file : installedFiles) {
      for (Path root : library.resolve("Application Support")) {
        if (file.startsWith(root) && file.getNameCount() >= root.getNameCount() + 2) {
          products.add(root.resolve(file.subpath(root.getNameCount(), root.getNameCount() + 2)));
        }
      }
      for (String location : List.of("Frameworks", "LaunchDaemons", "LaunchAgents", "PrivilegedHelperTools",
          "Extensions", "Audio/Plug-Ins/HAL")) {
        for (Path root : library.resolve(location)) {
          if (file.startsWith(root) && file.getNameCount() > root.getNameCount()) {
            systemComponents.add(root.resolve(file.getName(root.getNameCount())));
          }
        }
      }
    }

    for (Path component : systemComponents) {
      if (FileTree.exists(component)) {
        boolean framework = component.toString().endsWith(".framework");
        preserved.add(new PreservedFile(component, framework ? FileCategory.SHARED : FileCategory.SERVICE,
            "Installed with the plugin, but other software may use it"));
      }
    }
    if (preserved.stream().anyMatch(f -> f.category() == FileCategory.SERVICE)) {
      risks.add("The installer also added system services. They are preserved: "
          + "use the manufacturer uninstaller to remove them.");
    }

    for (Path product : products) {
      if (!FileTree.exists(product) || planned.contains(product)) {
        continue;
      }
      String obstacle;
      if (!users.isEmpty()) {
        obstacle = "Also used by " + String.join(", ", users);
      } else if (application.isPresent()) {
        obstacle = "May be used by " + application.get().getFileName();
      } else if (!packages.containsAll(receipts.packagesOf(product))) {
        obstacle = "Also installed by another package";
      } else if (remaining.stream().anyMatch(p -> dependsOn(p, product))) {
        obstacle = "Contains libraries used by another plugin";
      } else {
        obstacle = findObstacle(product, installedFiles);
      }
      if (obstacle != null) {
        preserved.add(new PreservedFile(product, FileCategory.SUPPORT, obstacle));
      } else {
        planned.add(product);
        List<Path> owners = selected.stream().filter(p -> installedFiles.contains(realPath(p.path())))
            .map(InstalledPlugin::path).toList();
        removals.add(new RemovalItem(plugin.displayName(), plugin.path(), info.bundleId(), product,
            FileCategory.SUPPORT, sizeOf(product), "Fully listed by the installer receipt "
            + String.join(", ", packages), owners.isEmpty() ? List.of(plugin.path()) : owners));
      }
    }
  }

  /**
   * Checks the content of a product directory.
   *
   * @return why it must be preserved, or null if it only contains files written by the installer
   */
  private static String findObstacle(Path product, Set<Path> installedFiles) {
    if (!Files.isDirectory(product) || Files.isSymbolicLink(product)) {
      return "Not a regular product directory";
    }
    try (Stream<Path> files = Files.walk(product)) {
      for (Path file : (Iterable<Path>) files::iterator) {
        Optional<FileCategory> category = PathNames.protectedCategory(product.getParent(), file);
        if (category.isPresent()) {
          return "Contains protected files (" + category.get().getText().toLowerCase() + ")";
        }
        if (!Files.isDirectory(file) && !installedFiles.contains(file)) {
          return "Contains files that were not created by the installer";
        }
      }
      return null;
    } catch (IOException | UncheckedIOException e) {
      return "Its content can't be read";
    }
  }

  /**
   * Reports settings, presets and support directories whose name matches the plugin. A matching name is not a proof of
   * ownership, and most of them hold user data: they are always preserved.
   */
  private void findRelatedFiles(InstalledPlugin plugin, BundleInfo info, List<RemovalItem> removals,
                                List<PreservedFile> preserved) {
    if (isSpecific(info.bundleId())) {
      preserve(preserved, library.resolve("Preferences/" + info.bundleId() + ".plist"), FileCategory.SETTINGS,
          "Personal settings");
      preserve(preserved, library.resolve("Application Support/" + info.bundleId()), FileCategory.SUPPORT,
          "May contain user data");
    }
    String manufacturer = manufacturerOf(plugin, info);
    if (!PathNames.isSafe(manufacturer)) {
      return;
    }
    for (Map.Entry<String, FileCategory> location : Map.of("Application Support", FileCategory.SUPPORT,
        "Audio/Presets", FileCategory.PRESET, "Preferences", FileCategory.SETTINGS).entrySet()) {
      for (Path root : library.resolve(location.getKey())) {
        Path vendor = root.resolve(manufacturer);
        Path product = PathNames.isSafe(plugin.name()) ? vendor.resolve(plugin.name()) : vendor;
        if (removals.stream().anyMatch(r -> r.path().startsWith(vendor))) {
          continue;
        }
        if (!product.equals(vendor) && Files.isDirectory(product)) {
          preserve(preserved, List.of(product), location.getValue(),
              location.getValue() == FileCategory.PRESET ? "Presets" : "Ownership can't be proven, may hold user data");
        } else {
          preserve(preserved, List.of(vendor), location.getValue(), "Shared by all products of " + manufacturer);
        }
      }
    }
  }

  private static void preserve(List<PreservedFile> preserved, List<Path> paths, FileCategory category,
                               String reason) {
    for (Path path : paths) {
      if (FileTree.exists(path) && preserved.stream().noneMatch(f -> f.path().startsWith(path))) {
        preserved.add(new PreservedFile(path, category, reason));
      }
    }
  }

  private List<SharedDependency> findDependencies(BundleInfo info, List<InstalledPlugin> remaining) {
    return info.libraries().stream()
        .map(lib -> new SharedDependency(lib, remaining.stream()
            .filter(p -> inspect(p.path()).libraries().contains(lib))
            .map(InstalledPlugin::displayName).toList()))
        .toList();
  }

  /** True if a plugin is a link to the given location, or loads a library from it. */
  private boolean dependsOn(InstalledPlugin plugin, Path location) {
    Path real = realPath(location);
    if (!Files.isSymbolicLink(location) && realPath(plugin.path()).startsWith(real)) {
      return true;
    }
    return inspect(plugin.path()).libraries().stream()
        .filter(lib -> !lib.startsWith("@"))
        .anyMatch(lib -> Path.of(lib).startsWith(location) || Path.of(lib).startsWith(real));
  }

  private BundleInfo inspect(Path path) {
    return bundles.computeIfAbsent(path, BundleInspector::inspect);
  }

  private static boolean sameBundle(BundleInfo a, BundleInfo b) {
    return a.bundleId() != null && a.bundleId().equalsIgnoreCase(b.bundleId());
  }

  /** Rejects missing, generic and Apple identifiers, which don't designate a single product. */
  static boolean isSpecific(String bundleId) {
    return PathNames.isSafe(bundleId) && bundleId.split("\\.").length >= 3
        && !bundleId.toLowerCase().startsWith("com.apple.") && !bundleId.toLowerCase().contains("yourcompany");
  }

  private static String manufacturerOf(InstalledPlugin plugin, BundleInfo info) {
    return plugin.manufacturer() != null && !plugin.manufacturer().isBlank() ? plugin.manufacturer()
        : info.manufacturer();
  }

  private static Path realPath(Path path) {
    try {
      return path.toRealPath();
    } catch (IOException e) {
      return path;
    }
  }

  /** Identifies an entry of the file system reached through linked directories. The entry itself is not followed. */
  private static Path locationOf(Path path) {
    return realPath(path.getParent()).resolve(path.getFileName());
  }

  private static long sizeOf(Path path) {
    try {
      return FileTree.summarize(path).size();
    } catch (IOException e) {
      return 0;
    }
  }

  private static boolean isRemovable(Path path) {
    try {
      return FileTree.summarize(path).removable();
    } catch (IOException e) {
      return false;
    }
  }
}
