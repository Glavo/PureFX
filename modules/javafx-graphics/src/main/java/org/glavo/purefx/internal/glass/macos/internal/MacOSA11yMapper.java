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

package org.glavo.purefx.internal.glass.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.a11y.*;

/// Maps semantic snapshots without inspecting the application tree.
@NotNullByDefault
public final class MacOSA11yMapper {
    /// Static conversion only.
    private MacOSA11yMapper() {}

    /// AppKit role identifier.
    public static String role(A11yRole role) {
        return switch (role) {
            case WINDOW -> "AXWindow";
            case BUTTON -> "AXButton";
            case TEXT, LIVE_REGION, STATUS, ALERT, TOOLTIP -> "AXStaticText";
            case SEPARATOR -> "AXSplitter";
            case IMAGE -> "AXImage";
            case MENU_BAR -> "AXMenuBar";
            case TEXT_FIELD -> "AXTextField";
            case SLIDER -> "AXSlider";
            case LIST -> "AXList";
            case CHECKBOX, SWITCH -> "AXCheckBox";
            case RADIO, TAB -> "AXRadioButton";
            case RADIO_GROUP -> "AXRadioGroup";
            case PROGRESS_BAR -> "AXProgressIndicator";
            case TAB_LIST -> "AXTabGroup";
            case COMBO_BOX -> "AXPopUpButton";
            case MENU -> "AXMenu";
            case MENU_ITEM -> "AXMenuItem";
            case DIALOG -> "AXSheet";
            case GRID, TABLE -> "AXTable";
            case GRID_CELL, CELL -> "AXCell";
            case TREE -> "AXOutline";
            case ROW, TREE_ITEM, LIST_ITEM -> "AXRow";
            default -> "AXGroup";
        };
    }

    /// Tests a published semantic flag.
    public static boolean has(A11yNodeSnapshot node, A11yFlag flag) {
        return (node.flags() & flag.mask()) != 0;
    }

    /// Redacts numeric and textual values equally.
    public static Object value(A11yNodeSnapshot n) {
        if (has(n, A11yFlag.PASSWORD) || has(n, A11yFlag.SENSITIVE))
            return "";
        if (n.valueNow() != null)
            return n.valueNow();
        return switch (n.role()) {
            case CHECKBOX, SWITCH, RADIO, TAB ->
                has(n, A11yFlag.MIXED) ? 2L : has(n, A11yFlag.CHECKED) || has(n, A11yFlag.SELECTED) ? 1L : 0L;
            default -> n.value() == null ? "" : n.value();
        };
    }
}
