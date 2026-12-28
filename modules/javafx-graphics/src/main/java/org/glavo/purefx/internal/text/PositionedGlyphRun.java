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

import org.glavo.purefx.internal.geom.Color;
import org.glavo.purefx.internal.font.model.GlyphRun;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// One visual span. Glyph offsets include the origin (x, y), so draw the run at (0, 0).
@SuppressWarnings("exports")
@NotNullByDefault
public final class PositionedGlyphRun {
    /// Absolute paragraph coordinates, in visual order.
    private final GlyphRun run;

    /// Physical pen origin before positioning.
    private final float x, y;

    /// Associated source style.
    private final TextStyle style;

    /// UTF-16 source ranges and original component counts.
    private final int @Unmodifiable [] clusters, ends, components;

    /// Takes ownership of newly emitted cluster metadata.
    PositionedGlyphRun(GlyphRun run, float x, float y, TextStyle style, int[] clusters, int[] ends, int[] components) {
        this(run, x, y, style, clusters, ends, components, 1);
    }

    private final float horizontalScale;

    /// Inline compression about x for horizontal digits in vertical text.
    public float horizontalScale() {
        return horizontalScale;
    }

    PositionedGlyphRun(GlyphRun run, float x, float y, TextStyle style, int[] clusters, int[] ends,
            int[] components, float horizontalScale) {
        this.horizontalScale = horizontalScale;
        this.run = run;
        this.x = x;
        this.y = y;
        this.style = style;
        this.clusters = clusters;
        this.ends = ends;
        this.components = components;
    }

    /// Render-ready immutable glyphs.
    public GlyphRun glyphRun() {
        return run;
    }

    /// Physical horizontal origin.
    public float x() {
        return x;
    }

    /// Physical vertical origin.
    public float y() {
        return y;
    }

    /// Foreground color.
    public Color color() {
        return style.color();
    }

    /// Source style including application metadata.
    public TextStyle style() {
        return style;
    }

    /// Inclusive UTF-16 source start for a visual glyph.
    public int cluster(int index) {
        return clusters[index];
    }

    /// Exclusive UTF-16 source end for a visual glyph.
    public int clusterEnd(int index) {
        return ends[index];
    }

    /// Number of component glyphs folded into this glyph.
    public int ligatureComponentCount(int index) {
        return components[index];
    }
}
