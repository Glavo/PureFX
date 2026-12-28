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

import org.glavo.purefx.internal.geom.Rect;
import org.jetbrains.annotations.NotNullByDefault;

/// Unscaled design metrics in font units with positive Y pointing up.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontMetrics(int unitsPerEm, int ascent, int descent, int lineGap, int capHeight, int xHeight,
        int underlinePosition, int underlineThickness, int strikeoutPosition,
        int strikeoutSize, Rect boundingBox) {
    /// Thickness of the strikeout stroke in design units.
    public int strikeoutThickness() {
        return strikeoutSize;
    }

    /// Scales all distances to a finite positive size.
    public ScaledMetrics scale(float fontSize) {
        float k = factor(fontSize);
        return new ScaledMetrics(fontSize, ascent * k, descent * k, lineGap * k, capHeight * k, xHeight * k,
                underlinePosition * k, underlineThickness * k, strikeoutPosition * k, strikeoutSize * k,
                new Rect(boundingBox.x() * k, boundingBox.y() * k, boundingBox.width() * k, boundingBox.height() * k));
    }

    /// Returns the design-to-local conversion.
    float factor(float size) {
        if (!(size > 0) || !Float.isFinite(size))
            throw new IllegalArgumentException("Invalid font size");
        return size / unitsPerEm;
    }
}
