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

import com.owlplug.controls.DialogLayout;
import com.owlplug.core.controllers.dialogs.AbstractDialogController;
import com.owlplug.core.utils.Async;
import com.owlplug.core.utils.FX;
import com.owlplug.plugin.components.PluginTaskFactory;
import com.owlplug.uninstall.components.OperationReport;
import com.owlplug.uninstall.model.Residue;
import com.owlplug.uninstall.model.UninstallResult;
import com.owlplug.uninstall.services.UninstallService;
import com.owlplug.uninstall.tasks.UninstallTask;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;

/**
 * Lists residues of previous uninstallations. Nothing is selected by default.
 */
@Controller
public class ResidueDialogController extends AbstractDialogController {

  @Autowired
  private UninstallService uninstallService;
  @Autowired
  private PluginTaskFactory taskFactory;

  private final Async.Sequence loadSequence = new Async.Sequence();
  private final Set<Residue> selected = new LinkedHashSet<>();
  private Label messageLabel;
  private VBox content;
  private Button removeButton;

  public ResidueDialogController() {
    super(760, 560);
  }

  @Override
  protected DialogLayout getLayout() {
    selected.clear();
    Label heading = new Label("Residues of previous uninstallations");
    heading.getStyleClass().add("heading-3");
    messageLabel = new Label("Searching ...");
    messageLabel.setWrapText(true);
    content = new VBox(10);
    ScrollPane scrollPane = new ScrollPane(content);
    scrollPane.setFitToWidth(true);
    VBox.setVgrow(scrollPane, Priority.ALWAYS);

    removeButton = new Button("Remove selected");
    removeButton.getStyleClass().add("button-danger");
    removeButton.setDisable(true);
    removeButton.setOnAction(e -> run());
    Button closeButton = new Button("Close");
    closeButton.setOnAction(e -> this.close());

    DialogLayout layout = new DialogLayout();
    layout.setHeading(heading);
    layout.setBody(new VBox(10, messageLabel, scrollPane));
    layout.setActions(removeButton, closeButton);
    return layout;
  }

  @Override
  protected void onDialogShow() {
    loadSequence.supply(uninstallService::findResidues).whenComplete((residues, error) -> FX.run(() -> {
      if (error != null) {
        messageLabel.setText("Residues can't be listed: " + error.getMessage());
        return;
      }
      messageLabel.setText(residues.isEmpty() ? "No residue found."
          : "Select what you want to remove. Files are backed up first. "
          + "Items without a checkbox must be reviewed manually.");
      content.getChildren().setAll(residues.stream().map(this::createView).toList());
    }));
  }

  private Node createView(Residue residue) {
    CheckBox checkBox = new CheckBox();
    checkBox.setVisible(residue.isRemovable());
    checkBox.setOnAction(e -> {
      if (checkBox.isSelected()) {
        selected.add(residue);
      } else {
        selected.remove(residue);
      }
      removeButton.setDisable(selected.isEmpty());
    });
    Label path = UninstallDialogController.createLine(residue.path().toString(), "label-emphase");
    Label explanation = UninstallDialogController.createLine(
        (residue.staleRecord() ? "OwlPlug entry" : residue.category().getText()) + ": " + residue.explanation(),
        "label-disabled");
    VBox texts = new VBox(2, path, explanation);
    HBox.setHgrow(texts, Priority.ALWAYS);
    HBox row = new HBox(8, checkBox, texts);
    row.setAlignment(Pos.CENTER_LEFT);
    return row;
  }

  private void run() {
    List<Residue> residues = List.copyOf(selected);
    removeButton.setDisable(true);
    content.setDisable(true);
    UninstallTask<UninstallResult> task = new UninstallTask<>("Clean up residues",
        (progress, stop) -> uninstallService.removeResidues(residues, progress));
    taskFactory.create(task)
        .setOnSucceeded(e -> {
          UninstallResult result = task.getResult();
          messageLabel.setText(result.recordsRemoved() + " obsolete entries removed.");
          content.setDisable(false);
          content.getChildren().setAll(UninstallDialogController.createLine(result.operation() == null ? ""
              : OperationReport.format(result.operation(), List.of()), "label-disabled"));
        })
        .setOnFailed(e -> {
          content.setDisable(false);
          messageLabel.setText("The operation failed: " + task.getException().getMessage());
        })
        .schedule();
  }
}
