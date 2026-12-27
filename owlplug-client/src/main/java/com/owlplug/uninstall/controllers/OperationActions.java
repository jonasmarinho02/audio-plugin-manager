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

import com.owlplug.controls.Dialog;
import com.owlplug.core.components.DialogManager;
import com.owlplug.core.utils.PlatformUtils;
import com.owlplug.plugin.components.PluginTaskFactory;
import com.owlplug.uninstall.components.OperationReport;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.services.UninstallService;
import com.owlplug.uninstall.tasks.UninstallTask;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Actions available on a past operation.
 */
@Component
public class OperationActions {

  @Autowired
  private UninstallService uninstallService;
  @Autowired
  private PluginTaskFactory taskFactory;
  @Autowired
  private DialogManager dialogManager;

  public void openReport(String operationId) {
    PlatformUtils.openFromDesktop(uninstallService.getReport(operationId).toFile());
  }

  /**
   * Restores files removed by an operation, then scans plugins again.
   *
   * @param operationId operation to undo
   * @param onCompleted called on the UI thread once files are restored
   */
  public void restore(String operationId, Runnable onCompleted) {
    UninstallTask<OperationRecord> task = new UninstallTask<>("Restore plugins",
        (progress, stop) -> uninstallService.restore(operationId, progress));
    taskFactory.create(task)
        .setOnSucceeded(e -> {
          OperationRecord operation = task.getResult();
          long missing = operation.getItems().stream().filter(i -> i.getStatus().isRestorable()).count();
          showMessage(missing == 0 ? "Files restored" : "Some files were not restored",
              operation.count(ItemStatus.RESTORED) + " item(s) restored.\n" + OperationReport.format(operation,
                  List.of()));
          // Restored files are detected again, with the notes and labels kept for their path
          taskFactory.createPluginScanTask(true).schedule();
          onCompleted.run();
        })
        .setOnFailed(e -> {
          showMessage("Files can't be restored", task.getException().getMessage());
          onCompleted.run();
        })
        .schedule();
  }

  private void showMessage(String title, String message) {
    Label label = new Label(message);
    label.setWrapText(true);
    ScrollPane scrollPane = new ScrollPane(label);
    scrollPane.setFitToWidth(true);
    scrollPane.setMaxHeight(350);
    Dialog dialog = dialogManager.newSimpleInfoDialog(new Label(title), scrollPane);
    dialog.show();
  }
}
