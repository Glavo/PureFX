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

package org.glavo.purefx.internal.font.table;

import org.jetbrains.annotations.NotNullByDefault;

/// Caller-owned accumulator of design-unit positioning adjustments.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GlyphPositionAdjustment {
    /// Horizontal and vertical placement deltas.
    private int xPlacement, yPlacement;
    /// Horizontal and vertical advance deltas.
    private int xAdvance, yAdvance;

    /// Starts with no adjustment.
    public GlyphPositionAdjustment() {
    }

    /// Resets all four deltas.
    public void clear() {
        xPlacement = yPlacement = xAdvance = yAdvance = 0;
    }

    /// Accumulates one ValueRecord.
    void add(int x, int y, int dx, int dy) {
        xPlacement += x;
        yPlacement += y;
        xAdvance += dx;
        yAdvance += dy;
    }

    /// Horizontal placement delta.
    public int xPlacement() {
        return xPlacement;
    }

    /// Vertical placement delta.
    public int yPlacement() {
        return yPlacement;
    }

    /// Horizontal advance delta.
    public int xAdvance() {
        return xAdvance;
    }

    /// Vertical advance delta.
    public int yAdvance() {
        return yAdvance;
    }
}
