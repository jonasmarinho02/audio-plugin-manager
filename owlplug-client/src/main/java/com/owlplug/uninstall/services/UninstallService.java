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

package com.owlplug.uninstall.services;

import com.owlplug.core.components.ApplicationDefaults;
import com.owlplug.core.model.OperatingSystem;
import com.owlplug.core.services.BaseService;
import com.owlplug.core.utils.FileUtils;
import com.owlplug.plugin.events.PluginUpdateEvent;
import com.owlplug.plugin.model.Plugin;
import com.owlplug.plugin.model.PluginDirectory;
import com.owlplug.plugin.repositories.PluginRepository;
import com.owlplug.plugin.services.PluginService;
import com.owlplug.uninstall.components.FileTree;
import com.owlplug.uninstall.components.InstallerReceipts;
import com.owlplug.uninstall.components.MacLibrary;
import com.owlplug.uninstall.components.MacPrivilegedShell;
import com.owlplug.uninstall.components.OperationReport;
import com.owlplug.uninstall.components.OperationStore;
import com.owlplug.uninstall.components.PkgutilReceipts;
import com.owlplug.uninstall.components.PrivilegedShell;
import com.owlplug.uninstall.components.RemovalEngine;
import com.owlplug.uninstall.components.RemovalPlanner;
import com.owlplug.uninstall.components.ResidueScanner;
import com.owlplug.uninstall.components.SafePathPolicy;
import com.owlplug.uninstall.model.FileCategory;
import com.owlplug.uninstall.model.InstalledPlugin;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.model.PluginPlan;
import com.owlplug.uninstall.model.RemovalItem;
import com.owlplug.uninstall.model.Residue;
import com.owlplug.uninstall.model.UninstallResult;
import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Uninstalls plugins and keeps the plugin database consistent with files on disk.
 */
@Service
public class UninstallService extends BaseService {

  private final Logger log = LoggerFactory.getLogger(this.getClass());

  @Autowired
  private PluginRepository pluginRepository;
  @Autowired
  private PluginService pluginService;
  @Autowired
  private ApplicationEventPublisher publisher;

  private OperationStore store;

  /**
   * Repairs operations interrupted by a crash, before any plugin scan.
   */
  @PostConstruct
  void initialize() {
    store = new OperationStore(dataDirectory().resolve("backups"));
    if (Files.isDirectory(store.getDirectory())) {
      createEngine().recover();
    }
  }

  Path dataDirectory() {
    return Path.of(ApplicationDefaults.getUserDataDirectory());
  }

  MacLibrary macLibrary() {
    return isMac() ? MacLibrary.ofCurrentUser() : null;
  }

  PrivilegedShell privilegedShell() {
    return isMac() ? new MacPrivilegedShell() : PrivilegedShell.NONE;
  }

  InstallerReceipts installerReceipts() {
    return isMac() ? new PkgutilReceipts() : InstallerReceipts.NONE;
  }

  private boolean isMac() {
    return OperatingSystem.MAC.equals(this.getApplicationDefaults().getRuntimePlatform().getOperatingSystem());
  }

  /**
   * Creates a planner for a user request. Metadata is cached by the planner, see {@link RemovalPlanner}.
   */
  public RemovalPlanner createPlanner() {
    return new RemovalPlanner(macLibrary(), installerReceipts());
  }

  /**
   * Returns every plugin listed by OwlPlug.
   */
  public List<InstalledPlugin> getInstalledPlugins() {
    return pluginRepository.findAll().stream().map(UninstallService::toInstalledPlugin).toList();
  }

  public static InstalledPlugin toInstalledPlugin(Plugin plugin) {
    return new InstalledPlugin(plugin.getName(), plugin.getManufacturerName(), plugin.getFormat(),
        Path.of(plugin.getPath()), plugin.getComponents().size());
  }

  /**
   * Uninstalls plugins. Must run in the task runner, never on the UI thread.
   *
   * @param plans     plans accepted by the user
   * @param progress  progress listener
   * @param cancelled checked between files
   * @throws IOException if the operation can't start or can't be recorded
   */
  public UninstallResult uninstall(List<PluginPlan> plans, RemovalEngine.Progress progress,
                                   BooleanSupplier cancelled) throws IOException {
    List<RemovalItem> items = plans.stream().flatMap(p -> p.removals().stream()).toList();
    OperationRecord operation = null;
    int removed;
    try {
      if (!items.isEmpty()) {
        String title = plans.size() == 1 ? "Uninstall " + plans.getFirst().plugin().displayName()
            : "Uninstall " + plans.size() + " plugins";
        operation = createEngine().remove(title, items, progress, cancelled);
        writeReport(operation, plans);
      }
    } finally {
      // Even if the operation failed half-way, entries must match what is really on disk
      removed = removeStaleRecords(plans.stream().map(p -> p.plugin().path()).toList());
    }
    return new UninstallResult(operation, plans, removed);
  }

  /**
   * Removes a directory located in a plugin directory.
   */
  public OperationRecord removeDirectory(PluginDirectory directory, RemovalEngine.Progress progress)
      throws IOException {
    Path path = Path.of(directory.getPath());
    OperationRecord operation = createEngine().remove("Remove directory " + directory.getName(),
        List.of(new RemovalItem(directory.getName(), path, null, path, FileCategory.DIRECTORY, 0,
            "Requested by the user", List.of())), progress, () -> false);
    writeReport(operation, List.of());
    OperationItem item = operation.getItems().getFirst();
    if (item.getStatus() != ItemStatus.REMOVED) {
      throw new IOException(directory.getName() + " was not removed. " + item.getMessage());
    }
    return operation;
  }

  public List<Residue> findResidues() {
    return new ResidueScanner(macLibrary()).scan(getInstalledPlugins(), pluginRoots(), store.findAll());
  }

  /**
   * Removes residues selected by the user.
   */
  public UninstallResult removeResidues(List<Residue> residues, RemovalEngine.Progress progress)
      throws IOException {
    List<RemovalItem> items = residues.stream().map(Residue::removal).filter(Objects::nonNull).toList();
    OperationRecord operation = null;
    if (!items.isEmpty()) {
      operation = createEngine().remove("Clean up " + items.size() + " residue(s)", items, progress, () -> false);
      writeReport(operation, List.of());
    }
    int removed = removeStaleRecords(residues.stream().filter(Residue::staleRecord).map(Residue::path).toList());
    return new UninstallResult(operation, List.of(), removed);
  }

  public List<OperationRecord> getHistory() {
    return store.findAll();
  }

  public OperationRecord restore(String operationId, RemovalEngine.Progress progress) throws IOException {
    OperationRecord operation = createEngine().restore(operationId, progress);
    writeReport(operation, List.of());
    return operation;
  }

  /**
   * Permanently deletes the backups of an operation, and removes it from history.
   */
  public void deleteOperation(String operationId) throws IOException {
    try (AutoCloseable lock = store.lock()) {
      store.delete(operationId);
    } catch (IOException | RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IOException(e);
    }
  }

  /**
   * Returns the text report of an operation.
   */
  public Path getReport(String operationId) {
    return store.getDirectory().resolve(operationId).resolve("report.txt");
  }

  private int removeStaleRecords(Collection<Path> paths) {
    int count = 0;
    for (Path path : paths) {
      if (!FileTree.exists(path)) {
        pluginRepository.deleteByPath(FileUtils.convertPath(path.toString()));
        count++;
      }
    }
    if (count > 0) {
      publisher.publishEvent(new PluginUpdateEvent());
    }
    return count;
  }

  private void writeReport(OperationRecord operation, List<PluginPlan> plans) {
    Path report = getReport(operation.getId());
    try {
      // A restoration completes the original report, which holds more details
      String previous = plans.isEmpty() && Files.exists(report) ? Files.readString(report) + "\n---- Updated\n" : "";
      Files.writeString(report, previous + OperationReport.format(operation, plans));
    } catch (IOException e) {
      log.error("Operation report can't be written: {}", report, e);
    }
  }

  private RemovalEngine createEngine() {
    return new RemovalEngine(store, new SafePathPolicy(pluginRoots(), macLibrary(), dataDirectory()),
        privilegedShell());
  }

  private Set<Path> pluginRoots() {
    Set<Path> roots = new HashSet<>();
    for (String directory : pluginService.getDirectoriesExplorationSet()) {
      roots.add(Path.of(directory));
    }
    // Plugins stay listed when their directory or format is disabled in settings
    for (Plugin plugin : pluginRepository.findAll()) {
      if (plugin.getScanDirectoryPath() != null) {
        roots.add(Path.of(plugin.getScanDirectoryPath()));
      }
    }
    return roots;
  }
}
