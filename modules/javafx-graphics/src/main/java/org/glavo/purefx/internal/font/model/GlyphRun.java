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

package org.glavo.purefx.internal.font.model;

import org.glavo.purefx.internal.geom.Rect;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, already positioned glyphs in a single font face.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GlyphRun {
    /// Referenced font face.
    private final FontResourceID fontID;
    /// Font size in local units.
    private final float fontSize;
    /// Shared orientation.
    private final GlyphOrientation orientation;
    /// Font-local glyph indices.
    private final int @Unmodifiable [] glyphIDs;
    /// Horizontal positions.
    private final float @Unmodifiable [] xOffsets;
    /// Vertical positions.
    private final float @Unmodifiable [] yOffsets;
    /// Conservative local bounds.
    private final Rect bounds;

    /// Whether the rasterizer must embolden outlines.
    private final boolean syntheticBold;
    private final boolean verticalLayout;

    /// True for glyphs in a vertical column, including unrotated ideographs.
    public boolean verticalLayout() { return verticalLayout; }
    /// Horizontal displacement per unit of ascent.
    private final float syntheticObliqueSkew;

    /// Whether the rasterizer must embolden outlines.
    public boolean syntheticBold() { return syntheticBold; }

    /// Horizontal displacement per unit of ascent.
    public float syntheticObliqueSkew() { return syntheticObliqueSkew; }

    /// Normalized design position.
    private final VariationCoordinates variations;

    /// Coordinates shared by every glyph in this run.
    public VariationCoordinates variations() { return variations; }

    /// Snapshots caller-owned arrays and validates all positions.
    private GlyphRun(FontResourceID fontID, float fontSize, GlyphOrientation orientation,
                     int[] glyphIDs, float[] xOffsets, float[] yOffsets, Rect bounds, VariationCoordinates variations,
                     boolean syntheticBold, float syntheticObliqueSkew, boolean verticalLayout) {
        this.verticalLayout = verticalLayout;
        if (!Float.isFinite(syntheticObliqueSkew)) throw new IllegalArgumentException("Invalid synthetic skew");
        this.syntheticBold = syntheticBold;
        this.syntheticObliqueSkew = syntheticObliqueSkew;
        this.variations = Objects.requireNonNull(variations);
        if (!Float.isFinite(fontSize) || fontSize <= 0) {
            throw new IllegalArgumentException("Invalid font size");
        }
        if (glyphIDs.length != xOffsets.length || glyphIDs.length != yOffsets.length) {
            throw new IllegalArgumentException("Glyph and offset counts differ");
        }
        this.fontID = Objects.requireNonNull(fontID);
        this.fontSize = fontSize;
        this.orientation = Objects.requireNonNull(orientation);
        this.bounds = Objects.requireNonNull(bounds);
        this.glyphIDs = glyphIDs.clone();
        this.xOffsets = xOffsets.clone();
        this.yOffsets = yOffsets.clone();
        for (int i = 0; i < glyphIDs.length; i++) {
            if (!Float.isFinite(this.xOffsets[i]) || !Float.isFinite(this.yOffsets[i])) {
                throw new IllegalArgumentException("Nonfinite glyph position");
            }
        }
    }

    /// Copies equally sized arrays, including empty runs.
    public static GlyphRun of(FontResourceID fontID, float fontSize, GlyphOrientation orientation,
                              int[] glyphIDs, float[] xOffsets, float[] yOffsets, Rect bounds) {
        return of(fontID, fontSize, orientation, glyphIDs, xOffsets, yOffsets, bounds, VariationCoordinates.DEFAULT);
    }

    /// Copies positioned glyphs from one design instance.
    public static GlyphRun of(FontResourceID fontID, float fontSize, GlyphOrientation orientation,
                              int[] glyphIDs, float[] xOffsets, float[] yOffsets, Rect bounds,
                              VariationCoordinates variations) {
        return of(fontID, fontSize, orientation, glyphIDs, xOffsets, yOffsets, bounds, variations, false, 0);
    }

    /// Copies positioned glyphs with the requested synthetic styling.
    public static GlyphRun of(FontResourceID fontID, float fontSize, GlyphOrientation orientation,
                              int[] glyphIDs, float[] xOffsets, float[] yOffsets, Rect bounds,
                              VariationCoordinates variations, boolean syntheticBold, float syntheticObliqueSkew) {
        return of(fontID, fontSize, orientation, glyphIDs, xOffsets, yOffsets, bounds, variations,
                syntheticBold, syntheticObliqueSkew, false);
    }

    /// Records writing direction independently of the rotation of individual glyphs.
    public static GlyphRun of(FontResourceID fontID, float fontSize, GlyphOrientation orientation,
                              int[] glyphIDs, float[] xOffsets, float[] yOffsets, Rect bounds,
                              VariationCoordinates variations, boolean syntheticBold, float syntheticObliqueSkew,
                              boolean verticalLayout) {
        return new GlyphRun(fontID, fontSize, orientation, glyphIDs, xOffsets, yOffsets, bounds, variations,
                syntheticBold, syntheticObliqueSkew, verticalLayout);
    }

    /// Creates a horizontal run.
    public static GlyphRun of(FontResourceID fontID, float fontSize, int[] glyphIDs,
                              float[] xOffsets, float[] yOffsets, Rect bounds) {
        return of(fontID, fontSize, GlyphOrientation.HORIZONTAL_0, glyphIDs, xOffsets, yOffsets, bounds);
    }

    /// Referenced font face.
    public FontResourceID fontID() {
        return fontID;
    }

    /// Font size in local units.
    public float fontSize() {
        return fontSize;
    }

    /// Shared orientation.
    public GlyphOrientation orientation() {
        return orientation;
    }

    /// Conservative local bounds.
    public Rect bounds() {
        return bounds;
    }

    /// Number of positioned glyphs.
    public int glyphCount() {
        return glyphIDs.length;
    }

    /// Whether no glyphs are present.
    public boolean isEmpty() {
        return glyphIDs.length == 0;
    }

    /// Font-local glyph indices.
    public int glyphID(int index) {
        return glyphIDs[index];
    }

    /// Horizontal positions.
    public float xOffset(int index) {
        return xOffsets[index];
    }

    /// Vertical positions.
    public float yOffset(int index) {
        return yOffsets[index];
    }

    /// Compares font, positions, orientation and bounds by value.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof GlyphRun run && fontID.equals(run.fontID)
                && verticalLayout == run.verticalLayout && syntheticBold == run.syntheticBold && Float.compare(syntheticObliqueSkew, run.syntheticObliqueSkew) == 0
                && variations.equals(run.variations) && fontSize == run.fontSize && orientation == run.orientation && bounds.equals(run.bounds)
                && Arrays.equals(glyphIDs, run.glyphIDs) && Arrays.equals(xOffsets, run.xOffsets)
                && Arrays.equals(yOffsets, run.yOffsets);
    }

    /// Hashes the same values used by equality.
    @Override
    public int hashCode() {
        int hash = fontID.hashCode();
        hash = 31 * hash + Float.hashCode(fontSize);
        hash = 31 * hash + orientation.hashCode();
        hash = 31 * hash + bounds.hashCode();
        hash = 31 * hash + variations.hashCode();
        hash = 31 * hash + Boolean.hashCode(syntheticBold);
        hash = 31 * hash + Float.hashCode(syntheticObliqueSkew);
        hash = 31 * hash + Boolean.hashCode(verticalLayout);
        hash = 31 * hash + Arrays.hashCode(glyphIDs);
        hash = 31 * hash + Arrays.hashCode(xOffsets);
        return 31 * hash + Arrays.hashCode(yOffsets);
    }

    /// Describes the run without dumping its arrays.
    @Override
    public String toString() {
        return "GlyphRun[fontID=" + fontID + ", fontSize=" + fontSize + ", orientation=" + orientation
                + ", glyphCount=" + glyphCount() + ", bounds=" + bounds + "]";
    }
}
