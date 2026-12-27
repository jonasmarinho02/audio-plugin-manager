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

import com.owlplug.uninstall.model.OperationItem;
import com.owlplug.uninstall.model.OperationRecord;
import com.owlplug.uninstall.model.PluginPlan;
import com.owlplug.uninstall.model.PreservedFile;
import com.owlplug.uninstall.model.SharedDependency;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Text report of an operation, detailed for each plugin.
 */
public final class OperationReport {

  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
      .withZone(ZoneId.systemDefault());

  private OperationReport() {
  }

  /**
   * Formats a report.
   *
   * @param operation journal of the operation
   * @param plans     plans of the removed plugins, may be empty
   */
  public static String format(OperationRecord operation, List<PluginPlan> plans) {
    StringBuilder report = new StringBuilder();
    report.append(operation.getTitle()).append("\nOperation: ").append(operation.getId())
        .append("\nDate: ").append(date(operation.getStartedAt())).append("\n");

    List<String> planned = plans.stream().map(p -> p.plugin().path().toString()).toList();
    for (PluginPlan plan : plans) {
      report.append("\n== ").append(plan.plugin().displayName()).append("\n")
          .append("Method: ").append(plan.method().getText()).append("\n");
      operation.getItems().stream().filter(i -> i.getOwnerPath().equals(plan.plugin().path().toString()))
          .forEach(item -> appendItem(report, item));
      for (PreservedFile file : plan.preserved()) {
        report.append("[Preserved] ").append(file.path()).append(" - ").append(file.reason()).append("\n");
      }
      for (SharedDependency dependency : plan.dependencies()) {
        report.append("[Dependency, preserved] ").append(dependency.path());
        if (!dependency.usedBy().isEmpty()) {
          report.append(" - used by ").append(String.join(", ", dependency.usedBy()));
        }
        report.append("\n");
      }
      plan.risks().forEach(risk -> report.append("[Note] ").append(risk).append("\n"));
    }
    operation.getItems().stream().filter(i -> !planned.contains(i.getOwnerPath())).forEach(item -> {
      report.append("\n== ").append(item.getOwner()).append("\n");
      appendItem(report, item);
    });
    return report.toString();
  }

  public static String date(long timestamp) {
    return DATE.format(Instant.ofEpochMilli(timestamp));
  }

  private static void appendItem(StringBuilder report, OperationItem item) {
    report.append("[").append(item.getStatus().getText()).append("] ").append(item.getPath());
    if (item.getMessage() != null) {
      report.append(" - ").append(item.getMessage());
    }
    report.append("\n");
  }
}
