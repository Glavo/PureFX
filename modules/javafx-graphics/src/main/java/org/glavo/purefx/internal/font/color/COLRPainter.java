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

package org.glavo.purefx.internal.font.color;

import org.glavo.purefx.internal.geom.Color;
import org.glavo.purefx.internal.geom.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Receives balanced paint commands in design units with Y pointing up.
@SuppressWarnings("exports")
@NotNullByDefault
public interface COLRPainter {
    /// Concatenates a local transform.
    void pushTransform(Affine transform);
    /// Restores the previous transform.
    void popTransform();
    /// Intersects with a glyph outline.
    void pushClipGlyph(int glyphID);
    /// Intersects with a design box.
    void pushClipRect(Rect bounds);
    /// Restores the previous clip.
    void popClip();
    /// Isolates the next paints for compositing.
    void pushLayer(COLRCompositeMode mode);
    /// Composites the isolated paints.
    void popLayer();
    /// Fills the current clip.
    void fillSolid(Color color);
    /// Fills with a three-point linear gradient.
    void fillLinearGradient(Point p0, Point p1, Point p2, COLRExtend extend, COLRColorLine colorLine);
    /// Fills between two circles.
    void fillRadialGradient(Point c0, float r0, Point c1, float r1, COLRExtend extend, COLRColorLine colorLine);
    /// Fills an angular sweep in degrees.
    void fillSweepGradient(Point center, float startAngleDegrees, float endAngleDegrees,
                           COLRExtend extend, COLRColorLine colorLine);
}
