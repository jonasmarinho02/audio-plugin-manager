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
import com.owlplug.core.utils.PlatformUtils;
import com.owlplug.plugin.components.PluginTaskFactory;
import com.owlplug.plugin.model.Plugin;
import com.owlplug.plugin.ui.PluginFormatBadgeView;
import com.owlplug.uninstall.components.FileTree;
import com.owlplug.uninstall.components.RemovalPlanner;
import com.owlplug.uninstall.model.InstalledPlugin;
import com.owlplug.uninstall.model.ItemStatus;
import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.PluginPlan;
import com.owlplug.uninstall.model.RemovalMethod;
import com.owlplug.uninstall.model.UninstallResult;
import com.owlplug.uninstall.services.UninstallService;
import com.owlplug.uninstall.tasks.UninstallTask;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;

/**
 * Reviews what an uninstallation will do, runs it, then displays the outcome of each plugin.
 */
@Controller
public class UninstallDialogController extends AbstractDialogController {

  @Autowired
  private UninstallService uninstallService;
  @Autowired
  private PluginTaskFactory taskFactory;
  @Autowired
  private OperationActions operationActions;

  private final Async.Sequence planSequence = new Async.Sequence();

  private List<InstalledPlugin> requested = List.of();
  private final Set<Path> excluded = new HashSet<>();
  private final Set<Path> expanded = new HashSet<>();
  private RemovalPlanner planner;
  private List<PluginPlan> accepted = List.of();
  private boolean reviewed;

  private Label heading;
  private Label summaryLabel;
  private VBox content;
  private ScrollPane scrollPane;
  private Button confirmButton;
  private Button closeButton;
  private DialogLayout layout;

  public UninstallDialogController() {
    super(760, 600);
    this.setOverlayClose(false);
  }

  /**
   * Opens the dialog for the given plugins. Nothing is removed until the user confirms.
   */
  public void show(List<Plugin> plugins) {
    requested = plugins.stream().map(UninstallService::toInstalledPlugin).toList();
    excluded.clear();
    expanded.clear();
    accepted = List.of();
    reviewed = false;
    planner = uninstallService.createPlanner();
    this.show();
  }

  @Override
  protected DialogLayout getLayout() {
    heading = new Label(requested.size() == 1 ? "Uninstall " + requested.getFirst().name()
        : "Uninstall " + requested.size() + " plugins");
    heading.getStyleClass().add("heading-3");

    summaryLabel = new Label("Analyzing plugins and related files ...");
    summaryLabel.setWrapText(true);
    summaryLabel.setMinHeight(Region.USE_PREF_SIZE);

    content = new VBox(6);
    scrollPane = new ScrollPane(content);
    scrollPane.setFitToWidth(true);
    scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    VBox.setVgrow(scrollPane, Priority.ALWAYS);

    confirmButton = new Button("Uninstall");
    confirmButton.getStyleClass().add("button-danger");
    confirmButton.setDisable(true);
    confirmButton.setOnAction(e -> run());
    closeButton = new Button("Cancel");
    closeButton.setOnAction(e -> this.close());

    layout = new DialogLayout();
    layout.setHeading(heading);
    layout.setBody(new VBox(10, summaryLabel, scrollPane));
    layout.setActions(confirmButton, closeButton);
    return layout;
  }

  @Override
  protected void onDialogShow() {
    refreshPlans();
  }

  /**
   * Computes plans again for the accepted plugins: what can be removed depends on the plugins that stay installed.
   */
  private void refreshPlans() {
    confirmButton.setDisable(true);
    boolean firstPass = !reviewed;
    planSequence.supply(() -> {
      List<InstalledPlugin> installed = uninstallService.getInstalledPlugins();
      if (firstPass) {
        // Plugins with a serious warning must be explicitly accepted by the user
        planner.plan(requested, installed).stream()
            .filter(p -> p.reviewRequired() || p.method() == RemovalMethod.MANUAL)
            .forEach(p -> excluded.add(p.plugin().path()));
      }
      List<InstalledPlugin> selected = requested.stream().filter(p -> !excluded.contains(p.path())).toList();
      List<InstalledPlugin> others = requested.stream().filter(p -> excluded.contains(p.path())).toList();
      return new Plans(planner.plan(selected, installed), planner.plan(others, installed));
    }).whenComplete((plans, error) -> FX.run(() -> {
      if (error != null) {
        summaryLabel.setText("Plugins can't be analyzed: " + error.getMessage());
        return;
      }
      reviewed = true;
      accepted = plans.accepted();
      display(plans);
    }));
  }

  private record Plans(List<PluginPlan> accepted, List<PluginPlan> excluded) {
  }

  private void display(Plans plans) {
    double position = scrollPane.getVvalue();
    content.getChildren().clear();
    for (InstalledPlugin plugin : requested) {
      plans.accepted().stream().filter(p -> p.plugin().equals(plugin)).findFirst()
          .ifPresent(p -> content.getChildren().add(createPlanView(p, true)));
      plans.excluded().stream().filter(p -> p.plugin().equals(plugin)).findFirst()
          .ifPresent(p -> content.getChildren().add(createPlanView(p, false)));
    }
    scrollPane.layout();
    scrollPane.setVvalue(position);

    long size = accepted.stream().mapToLong(PluginPlan::size).sum();
    int files = accepted.stream().mapToInt(p -> p.removals().size()).sum();
    int preserved = accepted.stream().mapToInt(p -> p.preserved().size() + p.dependencies().size()).sum();
    long admin = accepted.stream().filter(PluginPlan::adminRequired).count();
    StringBuilder text = new StringBuilder();
    text.append(files).append(" item(s) will be removed (").append(FileUtils.humanReadableByteCount(size, true))
        .append("), ").append(preserved).append(" related item(s) will be preserved.");
    if (!plans.excluded().isEmpty()) {
      text.append(" ").append(plans.excluded().size())
          .append(" plugin(s) are not included: check them to include them anyway.");
    }
    if (admin > 0) {
      text.append(" ").append(admin).append(" plugin(s) require administrator rights.");
    }
    text.append("\nA verified backup is created before each removal. Disk space is only released once you delete "
        + "the backup from the history. Close your DAW before continuing.");
    summaryLabel.setText(text.toString());
    confirmButton.setText("Uninstall " + accepted.size() + " plugin(s)");
    confirmButton.setDisable(accepted.isEmpty());
  }

  private Node createPlanView(PluginPlan plan, boolean included) {
    InstalledPlugin plugin = plan.plugin();
    CheckBox checkBox = new CheckBox();
    checkBox.setSelected(included);
    checkBox.setDisable(plan.method() == RemovalMethod.MANUAL);
    checkBox.setOnAction(e -> {
      if (checkBox.isSelected()) {
        excluded.remove(plugin.path());
      } else {
        excluded.add(plugin.path());
      }
      refreshPlans();
    });

    Label name = new Label(plugin.name());
    name.getStyleClass().add("label-emphase");
    Label details = new Label(plan.method() == RemovalMethod.DIRECT
        ? FileUtils.humanReadableByteCount(plan.size(), true)
        : FileUtils.humanReadableByteCount(plan.size(), true) + "  ·  " + plan.method().getText());
    details.getStyleClass().add("label-disabled");
    HBox title = new HBox(8, checkBox, new PluginFormatBadgeView(plugin.format(), this.getApplicationDefaults()),
        name, details);
    title.setAlignment(Pos.CENTER_LEFT);
    if (plan.reviewRequired()) {
      FontIcon icon = new FontIcon("mdi2a-alert-outline");
      icon.getStyleClass().add("label-warning");
      Label warning = new Label("Review", icon);
      warning.getStyleClass().add("label-warning");
      title.getChildren().add(warning);
    }

    VBox body = new VBox(4);
    plan.risks().forEach(risk -> body.getChildren().add(createLine(risk, "label-warning")));
    if (plan.officialUninstaller() != null) {
      Hyperlink link = new Hyperlink("Open " + plan.officialUninstaller().getFileName());
      link.setOnAction(e -> PlatformUtils.openFromDesktop(plan.officialUninstaller().toFile()));
      body.getChildren().add(link);
    }
    if (plan.adminRequired()) {
      body.getChildren().add(createLine("Administrator rights are required.", "label-warning"));
    }
    addSection(body, "Will be removed", plan.removals().stream()
        .map(r -> r.category().getText() + ": " + r.path() + "\n" + r.reason()).toList());
    addSection(body, "Will be preserved", plan.preserved().stream()
        .map(f -> f.category().getText() + ": " + f.path() + "\n" + f.reason()).toList());
    addSection(body, "Dependencies, always preserved", plan.dependencies().stream()
        .map(d -> d.path() + (d.usedBy().isEmpty() ? "" : "\nUsed by " + String.join(", ", d.usedBy()))).toList());

    TitledPane pane = new TitledPane(null, body);
    pane.setGraphic(title);
    pane.setAnimated(false);
    pane.setExpanded(expanded.contains(plugin.path()) || requested.size() == 1);
    pane.expandedProperty().addListener((obs, old, isExpanded) -> {
      if (isExpanded) {
        expanded.add(plugin.path());
      } else {
        expanded.remove(plugin.path());
      }
    });
    return pane;
  }

  private void run() {
    List<PluginPlan> plans = accepted;
    UninstallTask<UninstallResult> task = new UninstallTask<>("Uninstall plugins",
        (progress, stop) -> uninstallService.uninstall(plans, progress, stop));

    ProgressBar progressBar = new ProgressBar();
    progressBar.setMaxWidth(Double.MAX_VALUE);
    progressBar.progressProperty().bind(task.progressProperty());
    content.getChildren().setAll(progressBar);
    summaryLabel.setText("Waiting for other tasks to complete ...");
    summaryLabel.textProperty().bind(task.messageProperty());
    heading.setText("Uninstalling " + plans.size() + " plugin(s)");

    Button stopButton = new Button("Stop after current file");
    stopButton.setOnAction(e -> {
      task.requestStop();
      stopButton.setDisable(true);
    });
    closeButton.setText("Close");
    closeButton.setDisable(true);
    layout.setActions(stopButton, closeButton);

    taskFactory.create(task)
        .setOnSucceeded(e -> displayResult(task.getResult()))
        .setOnFailed(e -> {
          summaryLabel.textProperty().unbind();
          summaryLabel.setText("The operation failed: " + task.getException().getMessage()
              + "\nOpen the uninstall history to check what was done.");
          content.getChildren().clear();
          layout.setActions(closeButton);
          closeButton.setDisable(false);
        })
        .schedule();
  }

  private void displayResult(UninstallResult result) {
    summaryLabel.textProperty().unbind();
    long removed = result.plans().stream().filter(p -> !FileTree.exists(p.plugin().path())).count();
    long kept = result.plans().size() - removed;
    heading.setText(kept == 0 ? "Uninstallation completed" : "Uninstallation completed with issues");
    summaryLabel.setText(removed + " plugin(s) removed" + (kept == 0 ? "." : ", " + kept + " not removed.")
        + (result.operation() == null ? "" : " Files can be restored from the uninstall history."));

    content.getChildren().clear();
    for (PluginPlan plan : result.plans()) {
      boolean gone = !FileTree.exists(plan.plugin().path());
      FontIcon icon = new FontIcon(gone ? "mdi2c-check" : "mdi2a-alert-outline");
      icon.getStyleClass().add(gone ? "label-emphase" : "label-danger");
      Label name = new Label(plan.plugin().displayName(), icon);
      name.getStyleClass().add("label-emphase");
      VBox view = new VBox(2, name);
      if (result.operation() == null || plan.removals().isEmpty()) {
        view.getChildren().add(createLine(plan.method() == RemovalMethod.RECORD_ONLY
            ? "Obsolete entry removed" : "Removed with another entry", "label-disabled"));
      } else {
        for (OperationItem item : result.operation().getItems()) {
          if (item.getOwnerPath().equals(plan.plugin().path().toString())) {
            view.getChildren().add(createLine(item.getStatus().getText() + ": " + item.getPath()
                    + (item.getMessage() == null ? "" : "\n" + item.getMessage()),
                item.getStatus() == ItemStatus.REMOVED ? "label-disabled" : "label-danger"));
          }
        }
      }
      content.getChildren().add(view);
    }

    closeButton.setText("Close");
    closeButton.setDisable(false);
    if (result.operation() == null) {
      layout.setActions(closeButton);
      return;
    }
    Button reportButton = new Button("Open report");
    reportButton.setOnAction(e -> operationActions.openReport(result.operation().getId()));
    Button undoButton = new Button("Undo");
    undoButton.setDisable(!result.operation().isRestorable());
    undoButton.setOnAction(e -> {
      this.close();
      operationActions.restore(result.operation().getId(), () -> { });
    });
    layout.setActions(undoButton, reportButton, closeButton);
  }

  static void addSection(VBox body, String title, List<String> lines) {
    if (lines.isEmpty()) {
      return;
    }
    Label titleLabel = new Label(title);
    titleLabel.getStyleClass().add("label-emphase");
    body.getChildren().add(titleLabel);
    lines.forEach(line -> body.getChildren().add(createLine(line, "label-disabled")));
  }

  static Label createLine(String text, String styleClass) {
    Label label = new Label(text);
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    label.getStyleClass().add(styleClass);
    return label;
  }
}
