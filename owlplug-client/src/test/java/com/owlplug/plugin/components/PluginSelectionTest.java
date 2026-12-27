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

package com.owlplug.plugin.components;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.owlplug.plugin.model.Plugin;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class PluginSelectionTest {

  private final PluginSelection selection = new PluginSelection();
  private final Plugin synth = plugin("/p/Synth.vst3", "Acme");
  private final Plugin delay = plugin("/p/Delay.component", "ACME");
  private final Plugin reverb = plugin("/p/Reverb.vst", null);

  private static Plugin plugin(String path, String manufacturer) {
    Plugin plugin = new Plugin();
    plugin.setPath(path);
    plugin.setManufacturerName(manufacturer);
    return plugin;
  }

  @Test
  void singlePluginIsToggled() {
    selection.toggle(synth);
    assertEquals(List.of(synth), selection.getSelected());

    selection.toggle(synth);
    assertEquals(0, selection.sizeProperty().get());
  }

  @Test
  void severalPluginsAreCountedOnce() {
    selection.toggle(synth);
    selection.addAll(List.of(synth, delay, reverb));
    assertEquals(3, selection.sizeProperty().get());

    selection.clear();
    assertTrue(selection.getSelected().isEmpty());
  }

  @Test
  void pluginsAreSelectedByManufacturer() {
    Map<String, List<Plugin>> groups = PluginSelection.groupByManufacturer(List.of(synth, delay, reverb));
    selection.addAll(groups.get("acme"));

    assertEquals(List.of(synth, delay), selection.getSelected());
    assertEquals(List.of(reverb), groups.get("Unknown"));
  }

  @Test
  void selectionSurvivesReloadExceptForMissingPlugins() {
    selection.addAll(List.of(synth, delay));
    Plugin reloaded = plugin(synth.getPath(), "Acme");

    selection.synchronize(List.of(reloaded, reverb));

    assertEquals(1, selection.sizeProperty().get());
    assertSame(reloaded, selection.getSelected().getFirst());
    assertFalse(selection.contains(reverb));
  }
}
