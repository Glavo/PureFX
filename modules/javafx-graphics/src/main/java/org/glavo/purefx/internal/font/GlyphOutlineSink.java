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

package org.glavo.purefx.internal.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Receives closed contours at the requested scale and orientation.
@NotNullByDefault
public interface GlyphOutlineSink {
    /// Signals possible contour overlap before the first move of a TrueType raster outline.
    default void overlappingContours() {}

    /// Starts a contour.
    void moveTo(float x, float y);

    /// Adds a straight edge.
    void lineTo(float x, float y);

    /// Adds a quadratic edge.
    void quadTo(float cx, float cy, float x, float y);

    /// Adds a cubic edge.
    void cubicTo(float c1x, float c1y, float c2x, float c2y, float x, float y);

    /// Connects to the start and ends the contour.
    void closePath();
}
