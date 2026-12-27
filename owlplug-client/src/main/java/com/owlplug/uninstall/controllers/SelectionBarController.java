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

package com.owlplug.uninstall.controllers;

import com.owlplug.plugin.components.PluginSelection;
import com.owlplug.plugin.model.Plugin;
import com.owlplug.plugin.model.PluginFormat;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.kordamp.ikonli.javafx.FontIcon;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;

/**
 * Bar displayed above plugin lists, used to select several plugins and uninstall them.
 */
@Controller
public class SelectionBarController {

  @Autowired
  private PluginSelection selection;
  @Autowired
  private UninstallDialogController uninstallDialogController;
  @Autowired
  private HistoryDialogController historyDialogController;
  @Autowired
  private ResidueDialogController residueDialogController;

  private Label countLabel;
  private Supplier<Collection<Plugin>> allPlugins = List::of;
  private Supplier<Collection<Plugin>> visiblePlugins = List::of;

  /**
   * Creates the bar.
   *
   * @param allPlugins     returns every listed plugin
   * @param visiblePlugins returns plugins matching the current search and filters
   */
  public HBox createView(Supplier<Collection<Plugin>> allPlugins, Supplier<Collection<Plugin>> visiblePlugins) {
    this.allPlugins = allPlugins;
    this.visiblePlugins = visiblePlugins;

    Button selectAllButton = new Button("Select all results", new FontIcon("mdi2c-checkbox-multiple-marked-outline"));
    selectAllButton.setTooltip(new Tooltip("Select every plugin matching the current search and filters"));
    selectAllButton.setOnAction(e -> selection.addAll(visiblePlugins.get()));

    // Items depend on listed plugins: they are created each time the menu opens
    MenuButton selectByButton = new MenuButton("Select by");
    selectByButton.getItems().add(new MenuItem());
    selectByButton.setOnShowing(e -> selectByButton.getItems().setAll(createFormatMenu(), createManufacturerMenu()));

    countLabel = new Label();
    selection.versionProperty().addListener(e -> refresh());
    refresh();

    Button clearButton = new Button("Clear");
    clearButton.setOnAction(e -> selection.clear());
    clearButton.disableProperty().bind(selection.sizeProperty().isEqualTo(0));

    Region spacer = new Region();
    HBox.setHgrow(spacer, Priority.ALWAYS);

    MenuItem historyItem = new MenuItem("Uninstall history and restore", new FontIcon("mdi2h-history"));
    historyItem.setOnAction(e -> historyDialogController.show());
    MenuItem residueItem = new MenuItem("Find residues", new FontIcon("mdi2b-broom"));
    residueItem.setOnAction(e -> residueDialogController.show());
    MenuButton toolsButton = new MenuButton("History and cleanup", new FontIcon("mdi2h-history"), historyItem, residueItem);

    Button uninstallButton = new Button("Uninstall", new FontIcon("mdi2d-delete-outline"));
    uninstallButton.getStyleClass().add("button-danger");
    uninstallButton.disableProperty().bind(selection.sizeProperty().isEqualTo(0));
    uninstallButton.textProperty().bind(Bindings.when(selection.sizeProperty().isEqualTo(0))
        .then("Uninstall").otherwise(Bindings.concat("Uninstall (", selection.sizeProperty(), ")")));
    uninstallButton.setOnAction(e -> uninstallDialogController.show(selection.getSelected()));

    HBox bar = new HBox(5, selectAllButton, selectByButton, clearButton, countLabel, spacer, toolsButton,
        uninstallButton);
    bar.setAlignment(Pos.CENTER_LEFT);
    bar.setPadding(new Insets(5));
    bar.setMinHeight(Region.USE_PREF_SIZE);
    // The number of selected plugins must stay readable on small windows
    countLabel.setMinWidth(Region.USE_PREF_SIZE);
    uninstallButton.setMinWidth(Region.USE_PREF_SIZE);
    return bar;
  }

  /**
   * Updates the number of selected plugins, including those hidden by filters.
   */
  public void refresh() {
    if (countLabel == null) {
      return;
    }
    int count = selection.sizeProperty().get();
    Collection<Plugin> visible = visiblePlugins.get();
    long hidden = selection.getSelected().stream().filter(p -> !visible.contains(p)).count();
    countLabel.setText(count == 0 ? "No plugin selected"
        : count + " selected" + (hidden > 0 ? " (" + hidden + " hidden by filters)" : ""));
    countLabel.getStyleClass().setAll("label", count == 0 ? "label-disabled" : "label-emphase");
  }

  private Menu createFormatMenu() {
    Menu menu = new Menu("Format");
    for (PluginFormat format : PluginFormat.values()) {
      addItem(menu, format.getName(), allPlugins.get().stream().filter(p -> p.getFormat() == format).toList());
    }
    return menu;
  }

  private Menu createManufacturerMenu() {
    Menu menu = new Menu("Manufacturer");
    PluginSelection.groupByManufacturer(allPlugins.get()).forEach((name, plugins) -> addItem(menu, name, plugins));
    return menu;
  }

  private void addItem(Menu menu, String name, List<Plugin> plugins) {
    if (!plugins.isEmpty()) {
      MenuItem item = new MenuItem(name + " (" + plugins.size() + ")");
      item.setMnemonicParsing(false);
      item.setOnAction(e -> selection.addAll(plugins));
      menu.getItems().add(item);
    }
  }
}
