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

/// Independent state and disclosure flags.
@SuppressWarnings("exports")
@NotNullByDefault
public enum A11yFlag {
    /// Interaction is permitted.
    ENABLED,

    /// Can receive keyboard focus.
    FOCUSABLE,

    /// Currently owns keyboard focus.
    FOCUSED,

    /// Secure entry with no disclosed value.
    PASSWORD,

    /// Value withheld from clients.
    SENSITIVE,

    /// Blocks underlying elements.
    MODAL,

    /// Does not accept value edits.
    READ_ONLY,

    /// Checked option.
    CHECKED,

    /// Partially checked option.
    MIXED,

    /// Selected collection member.
    SELECTED,

    /// Associated popup is visible.
    EXPANDED;

    /// Bit in the snapshot flags.
    public int mask() {
        return 1 << ordinal();
    }
}
