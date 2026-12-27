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

package com.owlplug.uninstall.tasks;

import com.owlplug.core.tasks.AbstractTask;
import com.owlplug.core.tasks.TaskException;
import com.owlplug.core.tasks.TaskResult;
import com.owlplug.uninstall.components.RemovalEngine;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/**
 * Runs an operation of the uninstall service in the task queue, so that it never overlaps with a plugin scan.
 *
 * @param <T> result of the operation
 */
public class UninstallTask<T> extends AbstractTask {

  /**
   * Operation to run.
   */
  @FunctionalInterface
  public interface Operation<T> {
    T run(RemovalEngine.Progress progress, BooleanSupplier stopRequested) throws IOException;
  }

  private final Operation<T> operation;
  // The thread must not be interrupted while files are copied: stopping is only possible between two files
  private volatile boolean stopRequested = false;
  private volatile T result;

  public UninstallTask(String name, Operation<T> operation) {
    super(name);
    this.operation = operation;
  }

  @Override
  protected TaskResult start() throws Exception {
    try {
      result = operation.run((done, total, message) -> {
        this.updateProgress(done, Math.max(1, total));
        this.updateMessage(message);
      }, () -> stopRequested);
      this.updateProgress(1, 1);
      this.updateMessage(getName() + " completed");
      return completed();
    } catch (IOException e) {
      this.updateMessage(getName() + " failed");
      throw new TaskException(e.getMessage(), e);
    }
  }

  /**
   * Stops the operation after the current file.
   */
  public void requestStop() {
    stopRequested = true;
  }

  public T getResult() {
    return result;
  }
}
