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

package org.glavo.purefx.internal.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Alignment within the available inline extent.
@SuppressWarnings("exports")
@NotNullByDefault
public enum TextAlign {
    /// Logical leading edge.
    START,

    /// Center of the measure.
    CENTER,

    /// Logical trailing edge.
    END,

    /// Physical left or top.
    LEFT,

    /// Physical right or bottom.
    RIGHT,

    /// Distributes free space over eligible gaps on wrapped lines.
    JUSTIFY
}
