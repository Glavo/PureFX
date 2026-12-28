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

package test.org.glavo.purefx.font;

import org.glavo.purefx.internal.font.GlyphOutlineSink;
import org.jetbrains.annotations.NotNullByDefault;

/// Fixed-capacity recorder for small outline tests.
@NotNullByDefault
final class OutlineProbe implements GlyphOutlineSink {
    /// Ordered control points and endpoints.
    final float[] coords = new float[128];

    /// Coordinate cursor and verb counts.
    int used, contours, curves;

    /// Reuses the same storage for successive calls.
    void reset() {
        used = contours = curves = 0;
    }

    /// Records the start point.
    @Override
    public void moveTo(float x, float y) {
        lineTo(x, y);
    }

    /// Records one point.
    @Override
    public void lineTo(float x, float y) {
        coords[used++] = x;
        coords[used++] = y;
    }

    /// Records a quadratic control and endpoint.
    @Override
    public void quadTo(float cx, float cy, float x, float y) {
        curves++;
        lineTo(cx, cy);
        lineTo(x, y);
    }

    /// Records a cubic with both control points.
    @Override
    public void cubicTo(float a, float b, float c, float d, float x, float y) {
        curves++;
        lineTo(a, b);
        lineTo(c, d);
        lineTo(x, y);
    }

    /// Counts completed contours.
    @Override
    public void closePath() {
        contours++;
    }
}
