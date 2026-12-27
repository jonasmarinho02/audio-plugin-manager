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

import java.util.List;

/**
 * Outcome of a removal.
 *
 * @param operation      journal, null if there was no file to remove
 * @param plans          plans that were executed
 * @param recordsRemoved number of plugins that disappeared from the OwlPlug list
 */
public record UninstallResult(OperationRecord operation, List<PluginPlan> plans, int recordsRemoved) {
}
