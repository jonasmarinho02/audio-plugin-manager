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

/**
 * Journal entry of a file handled by an operation.
 */
public class OperationItem {

  private int id;
  private String owner;
  private String ownerPath;
  private String bundleId;
  private String path;
  private FileCategory category;
  private long size;
  private ItemStatus status = ItemStatus.PENDING;
  private String message;
  private String fileOwner;
  private String fileGroup;

  public OperationItem() {
  }

  /**
   * Creates a pending journal entry.
   */
  public OperationItem(int id, RemovalItem item) {
    this.id = id;
    this.owner = item.owner();
    this.ownerPath = item.ownerPath().toString();
    this.bundleId = item.bundleId();
    this.path = item.path().toString();
    this.category = item.category();
    this.size = item.size();
  }

  /**
   * Updates the status with an explanation for the user.
   */
  public void update(ItemStatus status, String message) {
    this.status = status;
    this.message = message;
  }

  public int getId() {
    return id;
  }

  public void setId(int id) {
    this.id = id;
  }

  public String getOwner() {
    return owner;
  }

  public void setOwner(String owner) {
    this.owner = owner;
  }

  public String getOwnerPath() {
    return ownerPath;
  }

  public void setOwnerPath(String ownerPath) {
    this.ownerPath = ownerPath;
  }

  public String getBundleId() {
    return bundleId;
  }

  public void setBundleId(String bundleId) {
    this.bundleId = bundleId;
  }

  public String getPath() {
    return path;
  }

  public void setPath(String path) {
    this.path = path;
  }

  public FileCategory getCategory() {
    return category;
  }

  public void setCategory(FileCategory category) {
    this.category = category;
  }

  public long getSize() {
    return size;
  }

  public void setSize(long size) {
    this.size = size;
  }

  public ItemStatus getStatus() {
    return status;
  }

  public void setStatus(ItemStatus status) {
    this.status = status;
  }

  public String getMessage() {
    return message;
  }

  public void setMessage(String message) {
    this.message = message;
  }

  public String getFileOwner() {
    return fileOwner;
  }

  public void setFileOwner(String fileOwner) {
    this.fileOwner = fileOwner;
  }

  public String getFileGroup() {
    return fileGroup;
  }

  public void setFileGroup(String fileGroup) {
    this.fileGroup = fileGroup;
  }
}
