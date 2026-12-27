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

/// Nonnegative dimensions.
@SuppressWarnings("exports")
@NotNullByDefault
public record Size(float width, float height) {
    /// Zero dimensions.
    public static final Size ZERO = new Size(0, 0);

    /// Rejects invalid dimensions.
    public Size {
        if (!(width >= 0 && height >= 0) || !Float.isFinite(width) || !Float.isFinite(height)) {
            throw new IllegalArgumentException("Invalid size");
        }
    }

    /// Returns whether either dimension vanishes.
    public boolean isEmpty() {
        return width == 0 || height == 0;
    }
}
