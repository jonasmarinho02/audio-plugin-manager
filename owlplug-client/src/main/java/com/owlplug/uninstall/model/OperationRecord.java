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

package com.owlplug.uninstall.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistent journal of a removal, used for history, restoration and crash recovery.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class OperationRecord {

  private String id;
  private String title;
  private long startedAt;
  private long completedAt;
  private boolean interrupted;
  private List<OperationItem> items = new ArrayList<>();

  public OperationRecord() {
  }

  public OperationRecord(String id, String title, long startedAt) {
    this.id = id;
    this.title = title;
    this.startedAt = startedAt;
  }

  /**
   * Returns true if the operation was started but never reached its end.
   */
  @JsonIgnore
  public boolean isInProgress() {
    return completedAt == 0;
  }

  @JsonIgnore
  public boolean isRestorable() {
    return !isInProgress() && items.stream().anyMatch(i -> i.getStatus().isRestorable());
  }

  public long count(ItemStatus status) {
    return items.stream().filter(i -> i.getStatus() == status).count();
  }

  public String getId() {
    return id;
  }

  public void setId(String id) {
    this.id = id;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public long getStartedAt() {
    return startedAt;
  }

  public void setStartedAt(long startedAt) {
    this.startedAt = startedAt;
  }

  public long getCompletedAt() {
    return completedAt;
  }

  public void setCompletedAt(long completedAt) {
    this.completedAt = completedAt;
  }

  public boolean isInterrupted() {
    return interrupted;
  }

  public void setInterrupted(boolean interrupted) {
    this.interrupted = interrupted;
  }

  public List<OperationItem> getItems() {
    return items;
  }

  public void setItems(List<OperationItem> items) {
    this.items = items;
  }
}
