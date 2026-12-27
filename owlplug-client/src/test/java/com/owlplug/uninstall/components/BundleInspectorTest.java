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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.owlplug.core.model.OperatingSystem;
import com.owlplug.core.model.RuntimePlatform;
import com.owlplug.plugin.model.BinaryArchitecture;
import com.owlplug.plugin.model.PluginFormat;
import com.owlplug.plugin.tasks.discovery.PluginFileCollector;
import com.owlplug.plugin.tasks.discovery.fileformats.PluginFile;
import com.owlplug.uninstall.TestPlugins;
import com.owlplug.uninstall.model.BundleInfo;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class BundleInspectorTest {

  @TempDir
  Path directory;
  private TestPlugins plugins;

  @BeforeEach
  void setUp() {
    plugins = new TestPlugins(directory);
  }

  private Set<String> collect(String folder, PluginFormat format) {
    RuntimePlatform mac = new RuntimePlatform("mac", OperatingSystem.MAC, "arm64");
    return new PluginFileCollector(mac).collect(plugins.pluginRoot().resolve(folder).toString(), format).stream()
        .map(PluginFile::getPluginFile).map(java.io.File::getName).collect(Collectors.toSet());
  }

  @Test
  void audioUnitIsIdentified() throws IOException {
    Path plugin = plugins.bundle("Components/Synth.component", "com.acme.audio.synth");
    TestPlugins.write(plugin.resolve("Contents/Info.plist"), """
        <?xml version="1.0" encoding="UTF-8"?>
        <plist version="1.0"><dict>
        <key>CFBundleIdentifier</key><string>com.acme.audio.synth</string>
        <key>CFBundleExecutable</key><string>Main</string>
        <key>AudioComponents</key><array><dict>
        <key>name</key><string>Acme Audio: Synth</string></dict></array>
        </dict></plist>
        """);

    assertEquals(Set.of("Synth.component"), collect("Components", PluginFormat.AU));
    BundleInfo info = BundleInspector.inspect(plugin);
    assertEquals("com.acme.audio.synth", info.bundleId());
    assertEquals("Acme Audio", info.manufacturer());
    assertEquals(BinaryArchitecture.UNIVERSAL, info.architecture());
  }

  @Test
  void vstAndVst3AreIdentified() throws IOException {
    plugins.bundle("VST/Synth.vst", "com.acme.synth.vst");
    Path vst3 = plugins.bundle("VST3/Synth.vst3", "com.acme.synth.vst3");
    plugins.bundle("VST3/Synth 2.vst3", "com.acme.synth2.vst3");
    TestPlugins.write(vst3.resolve("Contents/Resources/moduleinfo.json"),
        "{\"Factory Info\": {\"Vendor\": \"Acme GmbH\",},}");

    assertEquals(Set.of("Synth.vst"), collect("VST", PluginFormat.VST2));
    assertEquals(Set.of("Synth.vst3", "Synth 2.vst3"), collect("VST3", PluginFormat.VST3));
    assertEquals("Acme GmbH", BundleInspector.inspect(vst3).manufacturer());
  }

  @Test
  void singleArchitecturesAreDistinguished() throws IOException {
    Path arm = Files.write(directory.resolve("arm"), TestPlugins.machO(TestPlugins.ARM64));
    Path intel = Files.write(directory.resolve("intel"), TestPlugins.machO(TestPlugins.X64));

    assertEquals(BinaryArchitecture.ARM64, BundleInspector.inspect(arm).architecture());
    assertEquals(BinaryArchitecture.X64, BundleInspector.inspect(intel).architecture());
  }

  @Test
  void onlyExternalLibrariesAreDependencies() throws IOException {
    Path plugin = plugins.bundle("VST3/Synth.vst3", "com.acme.synth", "/usr/lib/libSystem.B.dylib",
        "@loader_path/../Frameworks/inside.dylib", "@rpath/Missing.framework/Missing");

    assertEquals(Set.of("@rpath/Missing.framework/Missing"), BundleInspector.inspect(plugin).libraries());
  }

  @Test
  void malformedFilesAreIgnored() throws IOException {
    Path plugin = plugins.pluginRoot().resolve("VST3/Broken.vst3");
    TestPlugins.write(plugin.resolve("Contents/Info.plist"), "not a plist");
    Files.createDirectories(plugin.resolve("Contents/MacOS"));
    byte[] truncated = java.util.Arrays.copyOf(TestPlugins.machO(TestPlugins.ARM64, "/a/b.dylib"), 70);
    Files.write(plugin.resolve("Contents/MacOS/Broken"), truncated);

    BundleInfo info = BundleInspector.inspect(plugin);

    assertNull(info.bundleId());
    assertTrue(info.libraries().isEmpty());
    assertEquals(BundleInfo.EMPTY, BundleInspector.inspect(directory.resolve("missing")));
  }
}
