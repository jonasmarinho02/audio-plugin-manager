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
import com.owlplug.core.utils.FileUtils;
import com.owlplug.uninstall.components.OperationReport;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.services.UninstallService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;

/**
 * Lists past operations, to restore or permanently delete their backups.
 */
@Controller
public class HistoryDialogController extends AbstractDialogController {

  @Autowired
  private UninstallService uninstallService;
  @Autowired
  private OperationActions operationActions;

  private final Async.Sequence loadSequence = new Async.Sequence();
  private Label messageLabel;
  private VBox content;

  public HistoryDialogController() {
    super(760, 560);
  }

  @Override
  protected DialogLayout getLayout() {
    Label heading = new Label("Uninstall history");
    heading.getStyleClass().add("heading-3");
    messageLabel = new Label("Loading ...");
    messageLabel.setWrapText(true);
    content = new VBox(12);
    ScrollPane scrollPane = new ScrollPane(content);
    scrollPane.setFitToWidth(true);
    VBox.setVgrow(scrollPane, Priority.ALWAYS);

    Button closeButton = new Button("Close");
    closeButton.setOnAction(e -> this.close());

    DialogLayout layout = new DialogLayout();
    layout.setHeading(heading);
    layout.setBody(new VBox(10, messageLabel, scrollPane));
    layout.setActions(closeButton);
    return layout;
  }

  @Override
  protected void onDialogShow() {
    refresh();
  }

  private void refresh() {
    loadSequence.supply(uninstallService::getHistory).thenAccept(history -> FX.run(() -> display(history)));
  }

  private void display(List<OperationRecord> history) {
    messageLabel.setText(history.isEmpty() ? "No plugin has been uninstalled yet."
        : "Backups are kept until you delete them.");
    content.getChildren().setAll(history.stream().map(this::createView).toList());
  }

  private Node createView(OperationRecord operation) {
    Label title = new Label(operation.getTitle());
    title.getStyleClass().add("label-emphase");
    long backupSize = operation.getItems().stream()
        .filter(i -> i.getStatus().isRestorable() || i.getStatus() == ItemStatus.RESTORED)
        .mapToLong(OperationItem::getSize).sum();
    Label details = UninstallDialogController.createLine(OperationReport.date(operation.getStartedAt()) + "  ·  "
        + summarize(operation) + "  ·  backup " + FileUtils.humanReadableByteCount(backupSize, true)
        + (operation.isInterrupted() ? "  ·  interrupted, then recovered" : ""), "label-disabled");

    Button restoreButton = new Button("Restore");
    restoreButton.setDisable(!operation.isRestorable());
    restoreButton.setOnAction(e -> {
      restoreButton.setDisable(true);
      this.close();
      operationActions.restore(operation.getId(), () -> { });
    });
    Button reportButton = new Button("Report");
    reportButton.setOnAction(e -> operationActions.openReport(operation.getId()));
    Button deleteButton = new Button("Delete backup");
    deleteButton.setOnAction(e -> {
      // Second click required: this is the only action that can't be undone
      if (!deleteButton.getStyleClass().contains("button-danger")) {
        deleteButton.getStyleClass().add("button-danger");
        deleteButton.setText("Delete permanently?");
        return;
      }
      deleteButton.setDisable(true);
      Async.run(() -> {
        try {
          uninstallService.deleteOperation(operation.getId());
        } catch (IOException ex) {
          throw new UncheckedIOException(ex);
        }
      }).whenComplete((result, error) -> FX.run(() -> {
        refresh();
        if (error != null) {
          messageLabel.setText("The backup can't be deleted: " + error.getMessage());
        }
      }));
    });

    for (Button button : List.of(restoreButton, reportButton, deleteButton)) {
      button.setMinWidth(Region.USE_PREF_SIZE);
    }
    VBox texts = new VBox(2, title, details);
    HBox.setHgrow(texts, Priority.ALWAYS);
    HBox row = new HBox(6, texts, restoreButton, reportButton, deleteButton);
    row.setAlignment(Pos.CENTER_LEFT);
    return row;
  }

  private static String summarize(OperationRecord operation) {
    StringBuilder summary = new StringBuilder();
    for (ItemStatus status : ItemStatus.values()) {
      long count = operation.count(status);
      if (count > 0) {
        summary.append(summary.isEmpty() ? "" : ", ").append(count).append(" ")
            .append(status.getText().toLowerCase());
      }
    }
    return summary.toString();
  }
}
