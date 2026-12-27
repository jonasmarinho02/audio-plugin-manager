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

import static com.owlplug.uninstall.TestPlugins.installed;
import static com.owlplug.uninstall.TestPlugins.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.owlplug.uninstall.TestPlugins;
import com.owlplug.uninstall.model.FileCategory;
import com.owlplug.uninstall.model.InstalledPlugin;
import com.owlplug.uninstall.model.PluginPlan;
import com.owlplug.uninstall.model.PreservedFile;
import com.owlplug.uninstall.model.RemovalItem;
import com.owlplug.uninstall.model.RemovalMethod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class RemovalPlannerTest {

  @TempDir
  Path directory;
  private TestPlugins plugins;
  private final Map<String, Set<Path>> receipts = new HashMap<>();
  private InstalledPlugin vst3;
  private InstalledPlugin au;

  @BeforeEach
  void setUp() throws IOException {
    directory = directory.toRealPath();
    plugins = new TestPlugins(directory);
    vst3 = installed(plugins.bundle("VST3/Synth.vst3", "com.acme.synth"), "Synth", "Acme");
    au = installed(plugins.bundle("Components/Synth.component", "com.acme.synth"), "Synth", "Acme");
  }

  private List<PluginPlan> plan(List<InstalledPlugin> selected, List<InstalledPlugin> installed) {
    InstallerReceipts source = new InstallerReceipts() {
      @Override
      public Set<String> packagesOf(Path path) {
        return receipts.entrySet().stream().filter(e -> e.getValue().contains(path)).map(Map.Entry::getKey)
            .collect(Collectors.toSet());
      }

      @Override
      public Set<Path> filesOf(String packageId) {
        return receipts.getOrDefault(packageId, Set.of());
      }
    };
    return new RemovalPlanner(plugins.macLibrary(), source).plan(selected, installed);
  }

  private static Set<Path> removed(PluginPlan plan) {
    return plan.removals().stream().map(RemovalItem::path).collect(Collectors.toSet());
  }

  private static FileCategory preservedAs(PluginPlan plan, Path path) {
    return plan.preserved().stream().filter(f -> f.path().equals(path)).map(PreservedFile::category)
        .findFirst().orElse(null);
  }

  private Path supportFile(String name) throws IOException {
    Path file = plugins.library().resolve("Application Support/Acme/Synth").resolve(name);
    write(file, "data");
    return file;
  }

  @Test
  void simplePluginIsRemovedDirectly() {
    PluginPlan plan = plan(List.of(vst3), List.of(vst3, au)).getFirst();

    assertEquals(RemovalMethod.DIRECT, plan.method());
    assertEquals(Set.of(vst3.path()), removed(plan));
    assertFalse(plan.reviewRequired());
    assertTrue(plan.size() > 0);
  }

  @Test
  void cacheIsKeptWhileAnotherFormatUsesIt() throws IOException {
    Path cache = plugins.library().resolve("Caches/com.acme.synth");
    write(cache.resolve("data"), "cache");

    PluginPlan alone = plan(List.of(vst3), List.of(vst3, au)).getFirst();
    assertFalse(removed(alone).contains(cache));
    assertEquals(FileCategory.CACHE, preservedAs(alone, cache));

    List<PluginPlan> both = plan(List.of(vst3, au), List.of(vst3, au));
    RemovalItem item = both.getFirst().removals().get(1);
    assertEquals(cache, item.path());
    assertEquals(Set.of(vst3.path(), au.path()), new HashSet<>(item.onlyAfterRemoved()));
    assertFalse(removed(both.get(1)).contains(cache), "Shared files must be planned once");
  }

  @Test
  void presetsLicensesAndSettingsArePreserved() throws IOException {
    Path presets = plugins.library().resolve("Audio/Presets/Acme/Synth");
    write(presets.resolve("Mine.aupreset"), "preset");
    Path settings = plugins.library().resolve("Preferences/com.acme.synth.plist");
    write(settings, "settings");
    Path support = supportFile("user.lic").getParent();

    PluginPlan plan = plan(List.of(vst3), List.of(vst3)).getFirst();

    assertEquals(Set.of(vst3.path()), removed(plan));
    assertEquals(FileCategory.PRESET, preservedAs(plan, presets));
    assertEquals(FileCategory.SETTINGS, preservedAs(plan, settings));
    assertEquals(FileCategory.SUPPORT, preservedAs(plan, support));
  }

  @Test
  void supportDirectoryIsRemovedOnlyWhenProvenExclusive() throws IOException {
    Path data = supportFile("engine.dat");
    Path support = data.getParent();
    receipts.put("com.acme.pkg", Set.of(vst3.path(), support, data));
    assertEquals(Set.of(vst3.path(), support), removed(plan(List.of(vst3), List.of(vst3)).getFirst()));

    Path created = supportFile("created-later.dat");
    assertFalse(removed(plan(List.of(vst3), List.of(vst3)).getFirst()).contains(support));

    // Protected files are kept even when the installer wrote them
    Files.delete(created);
    Path preset = supportFile("Factory.vstpreset");
    receipts.put("com.acme.pkg", Set.of(vst3.path(), support, data, preset));
    assertFalse(removed(plan(List.of(vst3), List.of(vst3)).getFirst()).contains(support));

    Files.delete(preset);
    receipts.put("com.acme.pkg", Set.of(vst3.path(), au.path(), support, data));
    assertFalse(removed(plan(List.of(vst3), List.of(vst3, au)).getFirst()).contains(support));
    assertTrue(removed(plan(List.of(vst3, au), List.of(vst3, au)).getFirst()).contains(support));
  }

  @Test
  void sharedDependencyIsReportedAndNeverRemoved() throws IOException {
    Path framework = plugins.library().resolve("Frameworks/Acme.framework");
    write(framework.resolve("Acme"), "library");
    String library = framework.resolve("Acme").toString();
    InstalledPlugin first = installed(plugins.bundle("VST3/One.vst3", "com.acme.one", library), "One", "Acme");
    InstalledPlugin second = installed(plugins.bundle("VST3/Two.vst3", "com.acme.two", library), "Two", "Acme");
    receipts.put("com.acme.pkg", Set.of(first.path(), framework, framework.resolve("Acme")));

    PluginPlan plan = plan(List.of(first), List.of(first, second)).getFirst();

    assertEquals(1, plan.dependencies().size());
    assertEquals(framework.toString(), plan.dependencies().getFirst().path());
    assertEquals(List.of(second.displayName()), plan.dependencies().getFirst().usedBy());
    assertEquals(Set.of(first.path()), removed(plan));
    assertEquals(FileCategory.SHARED, preservedAs(plan, framework));
  }

  @Test
  void pluginUsedByAnotherOneRequiresReview() throws IOException {
    InstalledPlugin wrapper = installed(plugins.bundle("VST3/Wrapper.vst3", "com.acme.wrapper",
        vst3.path().resolve("Contents/MacOS/Main").toString()), "Wrapper", "Acme");

    assertTrue(plan(List.of(vst3), List.of(vst3, wrapper)).getFirst().reviewRequired());
    assertFalse(plan(List.of(vst3, wrapper), List.of(vst3, wrapper)).getFirst().reviewRequired());
  }

  @Test
  void licenseInsidePluginRequiresReview() throws IOException {
    write(vst3.path().resolve("Contents/Resources/user.lic"), "key");
    write(au.path().resolve("Contents/Resources/LICENSE.txt"), "legal notice");

    assertTrue(plan(List.of(vst3), List.of(vst3)).getFirst().reviewRequired());
    assertFalse(plan(List.of(au), List.of(au)).getFirst().reviewRequired());
  }

  @Test
  void manufacturerUninstallerIsPreferred() throws IOException {
    Files.createDirectories(plugins.applications().resolve("Acme/Uninstall Other.app"));
    assertEquals(RemovalMethod.DIRECT, plan(List.of(vst3), List.of(vst3)).getFirst().method());

    Path uninstaller = Files.createDirectories(plugins.applications().resolve("Acme/Uninstall Synth.app"));
    PluginPlan plan = plan(List.of(vst3), List.of(vst3)).getFirst();
    assertEquals(RemovalMethod.OFFICIAL_UNINSTALLER, plan.method());
    assertEquals(uninstaller, plan.officialUninstaller());
    assertTrue(plan.reviewRequired());
  }

  @Test
  void missingPluginOnlyRemovesItsRecord() {
    InstalledPlugin missing = installed(plugins.pluginRoot().resolve("VST3/Gone.vst3"), "Gone", "Acme");

    PluginPlan plan = plan(List.of(missing), List.of(missing)).getFirst();

    assertEquals(RemovalMethod.RECORD_ONLY, plan.method());
    assertTrue(plan.removals().isEmpty());
  }

  @Test
  void linkIsRemovedWithoutItsTarget() throws IOException {
    Path link = plugins.pluginRoot().resolve("VST3/Alias.vst3");
    try {
      Files.createSymbolicLink(link, vst3.path());
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "Symbolic links are not available");
    }
    InstalledPlugin alias = installed(link, "Alias", "Acme");

    assertEquals(Set.of(link), removed(plan(List.of(alias), List.of(alias, vst3)).getFirst()));
    List<PluginPlan> both = plan(List.of(alias, vst3), List.of(alias, vst3));
    assertEquals(Set.of(link), removed(both.get(0)));
    assertEquals(Set.of(vst3.path()), removed(both.get(1)));
  }
}
