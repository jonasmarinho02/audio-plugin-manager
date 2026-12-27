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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.owlplug.AppTestContext;
import com.owlplug.core.components.ApplicationDefaults;
import com.owlplug.core.components.ApplicationPreferences;
import com.owlplug.core.model.Label;
import com.owlplug.core.utils.FileUtils;
import com.owlplug.plugin.model.Plugin;
import com.owlplug.plugin.model.PluginFormat;
import com.owlplug.plugin.repositories.PluginRepository;
import com.owlplug.plugin.services.PluginService;
import com.owlplug.project.model.DawProject;
import com.owlplug.uninstall.TestPlugins;
import com.owlplug.uninstall.components.InstallerReceipts;
import com.owlplug.uninstall.components.MacLibrary;
import com.owlplug.uninstall.components.PrivilegedShell;
import com.owlplug.uninstall.model.InstalledPlugin;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.model.PluginPlan;
import com.owlplug.uninstall.model.UninstallResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(classes = UninstallServiceTest.Config.class, properties = {
    "spring.datasource.url=jdbc:h2:mem:uninstall-service-test;DB_CLOSE_DELAY=-1",
    "spring.jpa.hibernate.ddl-auto=create-drop"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class UninstallServiceTest extends AppTestContext {

  @Configuration
  @EnableAutoConfiguration
  @EntityScan(basePackageClasses = {Label.class, Plugin.class, DawProject.class})
  @EnableJpaRepositories(basePackageClasses = PluginRepository.class)
  static class Config {
  }

  /** Service limited to a temporary directory. */
  static class IsolatedService extends UninstallService {

    private final Path directory;

    IsolatedService(Path directory) {
      this.directory = directory;
    }

    @Override
    Path dataDirectory() {
      return directory.resolve("data");
    }

    @Override
    MacLibrary macLibrary() {
      return new TestPlugins(directory).macLibrary();
    }

    @Override
    InstallerReceipts installerReceipts() {
      return InstallerReceipts.NONE;
    }

    @Override
    PrivilegedShell privilegedShell() {
      return PrivilegedShell.NONE;
    }
  }

  @TempDir
  Path directory;
  @MockitoBean
  private ApplicationDefaults applicationDefaults;
  @MockitoBean
  private ApplicationPreferences applicationPreferences;
  @MockitoBean
  private PluginService pluginService;
  @Autowired
  private PluginRepository pluginRepository;
  @Autowired
  private AutowireCapableBeanFactory beanFactory;

  private TestPlugins plugins;
  private Path synth;
  private Path delay;

  @BeforeEach
  void createPlugins() throws IOException {
    directory = directory.toRealPath();
    pluginRepository.deleteAll();
    plugins = new TestPlugins(directory);
    synth = plugins.bundle("VST3/Synth.vst3", "com.acme.synth");
    delay = plugins.bundle("VST3/Delay.vst3", "com.acme.delay");
    Mockito.when(pluginService.getDirectoriesExplorationSet()).thenReturn(Set.of(plugins.pluginRoot().toString()));
    save(synth);
    save(delay);
  }

  private void save(Path path) {
    Plugin plugin = new Plugin();
    plugin.setName(path.getFileName().toString());
    plugin.setPath(FileUtils.convertPath(path.toString()));
    plugin.setFormat(PluginFormat.VST3);
    pluginRepository.save(plugin);
  }

  /** Same steps as a new start of the application. */
  private UninstallService open() {
    IsolatedService service = new IsolatedService(directory);
    beanFactory.autowireBean(service);
    beanFactory.initializeBean(service, "uninstallService" + System.nanoTime());
    return service;
  }

  private static UninstallResult uninstall(UninstallService service, List<InstalledPlugin> selected)
      throws IOException {
    List<PluginPlan> plans = service.createPlanner().plan(selected, service.getInstalledPlugins());
    return service.uninstall(plans, (done, total, message) -> { }, () -> false);
  }

  @Test
  void removedPluginsStayRemovedAndRestorableAfterReopening() throws IOException {
    UninstallService service = open();
    InstalledPlugin selected = service.getInstalledPlugins().stream().filter(p -> p.path().equals(synth))
        .findFirst().orElseThrow();
    UninstallResult result = uninstall(service, List.of(selected));
    assertEquals(1, result.recordsRemoved());

    UninstallService reopened = open();

    assertEquals(List.of(delay), reopened.getInstalledPlugins().stream().map(InstalledPlugin::path).toList());
    OperationRecord operation = reopened.getHistory().getFirst();
    assertEquals(1, operation.count(ItemStatus.REMOVED));
    assertTrue(Files.readString(reopened.getReport(operation.getId())).contains("Synth.vst3"));

    reopened.restore(operation.getId(), (done, total, message) -> { });
    assertTrue(Files.exists(synth.resolve("Contents/Info.plist")));

    reopened.deleteOperation(operation.getId());
    assertTrue(open().getHistory().isEmpty());
    assertTrue(Files.exists(synth));
  }

  @Test
  void staleRecordIsRemovedWithoutOperation() throws IOException {
    UninstallService service = open();
    try (Stream<Path> files = Files.walk(synth)) {
      files.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
    }

    UninstallResult result = uninstall(service, service.getInstalledPlugins().stream()
        .filter(p -> !p.exists()).toList());

    assertEquals(1, result.recordsRemoved());
    assertTrue(service.getHistory().isEmpty());
    assertFalse(service.getInstalledPlugins().stream().anyMatch(p -> p.path().equals(synth)));
  }
}
