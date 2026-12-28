/*
 * Copyright (c) 2026 Glavo
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Glavo designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 */

package org.glavo.purefx.internal.glass.spi.a11y;

import org.jetbrains.annotations.NotNullByDefault;

/// Accessible node purpose.
@SuppressWarnings("exports")
@NotNullByDefault
public enum A11yRole {
    /// Top-level surface.
    WINDOW,

    /// Related elements.
    GROUP,

    /// Named content area.
    REGION,

    /// Invokable command.
    BUTTON,

    /// Static content.
    TEXT,

    /// Editable text.
    TEXT_FIELD,

    /// Numeric range or thumb.
    SLIDER,

    /// Indexed item container.
    LIST,

    /// Individual list entry.
    LIST_ITEM,

    /// Dialog surface.
    DIALOG,

    /// Content announced on change.
    LIVE_REGION,

    /// Binary or mixed selection.
    CHECKBOX,

    /// Binary setting.
    SWITCH,

    /// Mutually exclusive choice.
    RADIO,

    /// Set of mutually exclusive choices.
    RADIO_GROUP,

    /// Determinate or indeterminate completion.
    PROGRESS_BAR,

    /// Collection of page selectors.
    TAB_LIST,

    /// Selects a page.
    TAB,

    /// Content of the selected page.
    TAB_PANEL,

    /// Trigger for a list of choices.
    COMBO_BOX,

    /// Group of commands.
    MENU,

    /// A command within a menu.
    MENU_ITEM,

    /// Two-dimensional collection.
    GRID,

    /// Selectable grid entry.
    GRID_CELL,

    /// Hierarchical collection.
    TREE,

    /// Hierarchical entry.
    TREE_ITEM,

    /// Tabular collection.
    TABLE,

    /// Column label or sort trigger.
    COLUMN_HEADER,

    /// Table row.
    ROW,

    /// Table data cell.
    CELL,

    /// Adjustable splitter.
    SEPARATOR,

    /// Contextual help.
    TOOLTIP,

    /// Polite notification.
    STATUS,

    /// Urgent notification.
    ALERT,

    /// Application command strip.
    MENU_BAR,

    /// Image or video content.
    IMAGE
}
