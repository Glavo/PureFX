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

package org.glavo.purefx.internal.svg;

import org.glavo.purefx.internal.geom.Color;
import org.glavo.purefx.internal.geom.Affine;
import org.glavo.purefx.internal.geom.Rect;
import com.sun.javafx.geom.Path2D;
import com.sun.prism.BasicStroke;
import org.glavo.purefx.internal.font.color.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Compiled OpenType SVG artwork in design coordinates.
@NotNullByDefault
public final class SVGDocument {
    /// Compiled draw tree node.
    @NotNullByDefault
    sealed interface SVGNode permits SVGGroup, SVGShape {
        Rect objectBounds();

        Affine transform();

        float opacity();

        COLRCompositeMode blendMode();

        @Nullable
        ClipDef clip();

        default Rect transformedBounds() {
            return objectBounds().isEmpty() ? Rect.EMPTY
                    : transform().isIdentity() ? objectBounds() : transform().transformBounds(objectBounds());
        }
    }

    /// Group node with optional transform, clip, opacity, and blend mode.
    @NotNullByDefault
    record SVGGroup(
            Rect objectBounds,
            Affine transform,
            float opacity,
            COLRCompositeMode blendMode,
            @Nullable ClipDef clip,
            @Unmodifiable List<SVGNode> children) implements SVGNode {}

    /// Shape node carrying normalized vector geometry and resolved paints.
    @NotNullByDefault
    record SVGShape(
            Path2D path,
            Rect objectBounds,
            Affine transform,
            float opacity,
            COLRCompositeMode blendMode,
            @Nullable ClipDef clip,
            @Nullable PaintSpec fill,
            float fillOpacity,
            int fillRule,
            @Nullable PaintSpec stroke,
            float strokeOpacity,
            @Nullable BasicStroke strokeStyle) implements SVGNode {}

    /// Combined clip geometry in local coordinates.
    @NotNullByDefault
    record ClipDef(
            Path2D path,
            boolean objectBoundingBox,
            Affine transform) {}

    /// Resolved paint source for fill or stroke.
    @NotNullByDefault
    sealed interface PaintSpec permits PaintSpec.Solid, PaintSpec.Current, PaintSpec.Grad, PaintSpec.Palette {
        /// An indexed color resolved when the document is painted.
        @NotNullByDefault
        record Palette(SVGColorParser.ColorValue.Palette value) implements PaintSpec {}

        /// Concrete sRGB color.
        @NotNullByDefault
        record Solid(Color color) implements PaintSpec {}

        /// Dynamic `currentColor` resolved at paint time.
        @NotNullByDefault
        record Current() implements PaintSpec {}

        /// Linear or radial gradient reference.
        @NotNullByDefault
        record Grad(GradientDef gradient) implements PaintSpec {}

        /// Shared dynamic `currentColor` marker.
        Current CURRENT = new Current();
    }

    /// Resolved gradient stop referencing either a concrete color or `currentColor`.
    @NotNullByDefault
    record StopDef(float offset, @Nullable Color color, boolean usesCurrentColor, float opacity,
            SVGColorParser.ColorValue.@Nullable Palette palette) {}

    /// Normalized gradient definition supporting both `objectBoundingBox` and `userSpaceOnUse`.
    @NotNullByDefault
    record GradientDef(
            boolean radial,
            float x1, float y1, float x2, float y2,
            float cx, float cy, float r,
            boolean objectBoundingBox,
            COLRExtend spread,
            Affine transform,
            @Unmodifiable List<StopDef> stops) {}

    /// Additional drawing operations for SVG artwork.
    public interface Painter extends COLRPainter {
        void pushClip(Path2D path);

        void pushLayer(COLRCompositeMode mode, float opacity);
    }

    private final SVGGroup root;

    SVGDocument(SVGGroup root) {
        this.root = root;
    }

    /// Draws about the baseline origin without fitting the glyph to the SVG viewport.
    public void paint(Painter painter, Color foreground, @Nullable ColorPalette palette, int paletteIndex) {
        new SVGRenderer(painter, foreground, palette, paletteIndex).paint(root);
    }

    /// Reusable document index for a range of OpenType glyphs.
    @NotNullByDefault
    public static final class OpenTypeGlyphs {
        /// Shared XML, CSS and local reference index.
        private final SVGTreeBuilder builder;

        /// Parses UTF-8 artwork with the standard resource limits.
        public OpenTypeGlyphs(byte[] xmlUTF8, SVGParseOptions options) {
            if (xmlUTF8.length > options.maxDocumentBytes())
                throw new SVGException("Oversized SVG glyph");
            var root = SVGXMLParser.parse(new String(xmlUTF8, StandardCharsets.UTF_8), options);
            if (!root.tag().equals("svg"))
                throw new SVGException("Expected an SVG root");
            builder = new SVGTreeBuilder(root, options);
        }

        /// Compiles only the selected ancestor chain and subtree, preserving shared definitions.
        public synchronized @Nullable SVGDocument glyph(int id) {
            if (id < 0)
                throw new IllegalArgumentException("Negative glyph index");
            return builder.glyph(id);
        }
    }

}
