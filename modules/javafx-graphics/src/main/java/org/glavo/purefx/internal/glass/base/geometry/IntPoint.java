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
public record IntPoint(int x, int y) {
    /// The origin.
    public static final IntPoint ZERO = new IntPoint(0, 0);

    /// Translates exactly, throwing ArithmeticException on overflow.
    public IntPoint translate(int dx, int dy) {
        return new IntPoint(Math.addExact(x, dx), Math.addExact(y, dy));
    }
}
