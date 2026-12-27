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

package org.glavo.purefx.internal.glass.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Axis-aligned rectangle with exclusive right and bottom edges.
@SuppressWarnings("exports")
@NotNullByDefault
public record IntRect(int x, int y, int width, int height) {
    /// Empty rectangle at the origin.
    public static final IntRect EMPTY = new IntRect(0, 0, 0, 0);

    /// Rejects invalid dimensions and unrepresentable edges.
    public IntRect {
        if (width < 0 || height < 0
                || (long) x + width > Integer.MAX_VALUE || (long) y + height > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid rectangle");
        }
    }

    /// Places the given size at the origin.
    public static IntRect ofSize(IntSize size) {
        return new IntRect(0, 0, size.width(), size.height());
    }

    /// Exclusive right edge.
    public int right() {
        return x + width;
    }

    /// Exclusive bottom edge.
    public int bottom() {
        return y + height;
    }

    /// Returns the dimensions.
    public IntSize size() {
        return new IntSize(width, height);
    }

    /// Returns whether the area is zero.
    public boolean isEmpty() {
        return width == 0 || height == 0;
    }

    /// Tests half-open containment.
    public boolean contains(int px, int py) {
        return px >= x && py >= y && px < right() && py < bottom();
    }

    /// Tests whether all edges lie inside or on this rectangle.
    public boolean contains(IntRect other) {
        return x <= other.x && y <= other.y && right() >= other.right() && bottom() >= other.bottom();
    }

    /// Tests for positive-area overlap.
    public boolean intersects(IntRect other) {
        return !isEmpty() && !other.isEmpty() && x < other.right() && other.x < right()
                && y < other.bottom() && other.y < bottom();
    }

    /// Returns the overlap or EMPTY.
    public IntRect intersect(IntRect other) {
        if (!intersects(other)) {
            return EMPTY;
        }
        int left = Math.max(x, other.x);
        int top = Math.max(y, other.y);
        return new IntRect(left, top, Math.min(right(), other.right()) - left,
                Math.min(bottom(), other.bottom()) - top);
    }

    /// Returns the bounding rectangle, ignoring empty operands.
    public IntRect union(IntRect other) {
        if (isEmpty()) {
            return other;
        }
        if (other.isEmpty()) {
            return this;
        }
        int left = Math.min(x, other.x);
        int top = Math.min(y, other.y);
        return new IntRect(left, top, Math.max(right(), other.right()) - left,
                Math.max(bottom(), other.bottom()) - top);
    }
}
