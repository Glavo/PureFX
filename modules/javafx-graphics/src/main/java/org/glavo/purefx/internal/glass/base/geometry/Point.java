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

/// A position in two dimensions.
@SuppressWarnings("exports")
@NotNullByDefault
public record Point(float x, float y) {
    /// The origin.
    public static final Point ZERO = new Point(0, 0);

    /// Rejects nonfinite coordinates.
    public Point {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("Invalid point");
        }
    }

    /// Adds coordinates.
    public Point add(Point other) {
        return new Point(x + other.x, y + other.y);
    }

    /// Subtracts coordinates.
    public Point subtract(Point other) {
        return new Point(x - other.x, y - other.y);
    }

    /// Scales about the origin.
    public Point scale(float factor) {
        return new Point(x * factor, y * factor);
    }

    /// Returns Euclidean distance.
    public float distanceTo(Point other) {
        return (float) Math.hypot((double) x - other.x, (double) y - other.y);
    }

    /// Interpolates from this point at zero to other at one.
    public Point lerp(Point other, float t) {
        return new Point((float) ((1.0 - t) * x + t * other.x()),
                (float) ((1.0 - t) * y + t * other.y()));
    }
}
