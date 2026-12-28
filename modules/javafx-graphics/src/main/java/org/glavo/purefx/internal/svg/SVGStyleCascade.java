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
import com.sun.javafx.geom.Path2D;
import com.sun.prism.BasicStroke;
import org.glavo.purefx.internal.font.color.COLRCompositeMode;
import org.glavo.purefx.internal.svg.SVGColorParser.ColorValue;
import org.glavo.purefx.internal.svg.SVGXMLParser.XMLElement;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.purefx.internal.svg.SVGDocument.*;
import static org.glavo.purefx.internal.svg.SVGTreeBuilder.*;

/// Resolves presentation attributes, CSS and inherited paint state.
@NotNullByDefault
final class SVGStyleCascade {
    /// Inherited presentation state carried during tree compilation.
    @NotNullByDefault
    record InheritedState(
            @Nullable PaintSpec fill,
            float fillOpacity,
            int fillRule,
            @Nullable PaintSpec stroke,
            float strokeOpacity,
            float strokeWidth,
            int lineCap,
            int lineJoin,
            float miterLimit,
            float @Unmodifiable [] dashArray,
            float dashOffset,
            @Nullable Color localColor,
            boolean localColorIsRoot,
            boolean visible) {
        /// SVG initial property values.
        static final InheritedState INITIAL = new InheritedState(
                new PaintSpec.Solid(Color.BLACK),
                1f,
                Path2D.WIND_NON_ZERO,
                null,
                1f,
                1f,
                BasicStroke.CAP_BUTT,
                BasicStroke.JOIN_MITER,
                4f,
                new float[0],
                0f,
                null,
                true,
                true);
    }

    /// Source of gradient definitions and viewport-relative lengths.
    private final SVGTreeBuilder tree;

    /// Rules collected from the document.
    private final SVGCSS css;

    /// Binds the cascade to a single compilation.
    SVGStyleCascade(SVGTreeBuilder tree, SVGCSS css) {
        this.tree = tree;
        this.css = css;
    }

    /// Merges presentation attributes, CSS `<style>` rules, and inline `style="..."` in cascade order.
    Map<String, String> resolveProps(XMLElement element) {
        var map = new LinkedHashMap<String, String>();
        for (var entry : element.attributes().entrySet()) {
            String k = entry.getKey().toLowerCase(Locale.ROOT);
            if (!k.equals("style") && !k.equals("id") && !k.equals("class") && !k.equals("d")
                    && !k.equals("points") && !k.equals("transform")) {
                map.put(k, entry.getValue());
            }
        }
        map.putAll(css.resolve(element));
        @Nullable
        String inline = element.attr("style");
        if (inline != null && !inline.isBlank()) {
            map.putAll(SVGCSS.parseDeclarations(inline));
        }
        return map;
    }

    /// Derives the child {@link InheritedState} from resolved properties and parent state.
    InheritedState deriveState(Map<String, String> props, InheritedState parent) {
        @Nullable
        Color localColor = parent.localColor();
        boolean localColorIsRoot = parent.localColorIsRoot();
        @Nullable
        String colorAttr = props.get("color");
        if (colorAttr != null) {
            @Nullable
            ColorValue parsed = SVGColorParser.parse(colorAttr);
            if (parsed instanceof ColorValue.Solid solid) {
                localColor = solid.color();
                localColorIsRoot = false;
            } else if (parsed instanceof ColorValue.CurrentColor) {
                localColor = parent.localColor();
                localColorIsRoot = parent.localColorIsRoot();
            }
        }

        @Nullable
        PaintSpec fill = parent.fill();
        @Nullable
        String fillAttr = props.get("fill");
        if (fillAttr != null) {
            fill = parsePaint(fillAttr, localColor, localColorIsRoot);
        }

        float fillOpacity = parent.fillOpacity();
        @Nullable
        String fillOpAttr = props.get("fill-opacity");
        if (fillOpAttr != null) {
            fillOpacity = clampOpacity(fillOpAttr);
        }

        int fillRule = parent.fillRule();
        @Nullable
        String fillRuleAttr = props.get("fill-rule");
        if (fillRuleAttr != null) {
            fillRule = fillRuleAttr.equalsIgnoreCase("evenodd") ? Path2D.WIND_EVEN_ODD : Path2D.WIND_NON_ZERO;
        }

        @Nullable
        PaintSpec stroke = parent.stroke();
        @Nullable
        String strokeAttr = props.get("stroke");
        if (strokeAttr != null) {
            stroke = parsePaint(strokeAttr, localColor, localColorIsRoot);
        }

        float strokeOpacity = parent.strokeOpacity();
        @Nullable
        String strokeOpAttr = props.get("stroke-opacity");
        if (strokeOpAttr != null) {
            strokeOpacity = clampOpacity(strokeOpAttr);
        }

        float strokeWidth = parent.strokeWidth();
        @Nullable
        String swAttr = props.get("stroke-width");
        if (swAttr != null) {
            @Nullable
            Float parsed = parseLength(swAttr, tree.diagRef, tree.options.defaultDPI());
            if (parsed != null && parsed >= 0f) {
                strokeWidth = parsed;
            }
        }

        int lineCap = parent.lineCap();
        @Nullable
        String capAttr = props.get("stroke-linecap");
        if (capAttr != null) {
            lineCap = switch (capAttr.trim().toLowerCase(Locale.ROOT)) {
                case "round" -> BasicStroke.CAP_ROUND;
                case "square" -> BasicStroke.CAP_SQUARE;
                default -> BasicStroke.CAP_BUTT;
            };
        }

        int lineJoin = parent.lineJoin();
        @Nullable
        String joinAttr = props.get("stroke-linejoin");
        if (joinAttr != null) {
            lineJoin = switch (joinAttr.trim().toLowerCase(Locale.ROOT)) {
                case "round" -> BasicStroke.JOIN_ROUND;
                case "bevel" -> BasicStroke.JOIN_BEVEL;
                default -> BasicStroke.JOIN_MITER;
            };
        }

        float miterLimit = parent.miterLimit();
        @Nullable
        String miterAttr = props.get("stroke-miterlimit");
        if (miterAttr != null) {
            float parsed = tree.parseFloatOr(miterAttr, 4f, 0f);
            if (Float.isFinite(parsed) && parsed >= 1f) {
                miterLimit = parsed;
            }
        }

        float @Unmodifiable [] dashArray = parent.dashArray();
        @Nullable
        String dashAttr = props.get("stroke-dasharray");
        if (dashAttr != null) {
            if (dashAttr.trim().equalsIgnoreCase("none")) {
                dashArray = new float[0];
            } else {
                float[] parsed = parseFloatList(dashAttr);
                boolean positive = false;
                for (int i = 0; i < parsed.length; i++) {
                    parsed[i] = Math.max(0f, parsed[i]);
                    positive |= parsed[i] > 0f;
                }
                dashArray = positive ? parsed : new float[0];
            }
        }

        float dashOffset = parent.dashOffset();
        @Nullable
        String dashOffAttr = props.get("stroke-dashoffset");
        if (dashOffAttr != null) {
            @Nullable
            Float parsed = parseLength(dashOffAttr, tree.diagRef, tree.options.defaultDPI());
            if (parsed != null && Float.isFinite(parsed)) {
                dashOffset = parsed;
            }
        }

        boolean visible = parent.visible();
        @Nullable
        String visAttr = props.get("visibility");
        if (visAttr != null) {
            String v = visAttr.trim().toLowerCase(Locale.ROOT);
            visible = !(v.equals("hidden") || v.equals("collapse"));
        }

        return new InheritedState(
                fill, fillOpacity, fillRule,
                stroke, strokeOpacity, strokeWidth,
                lineCap, lineJoin, miterLimit,
                dashArray, dashOffset,
                localColor, localColorIsRoot, visible);
    }

    /// Parses a paint attribute (`none`, `currentColor`, `url(#id)`, or concrete color).
    private @Nullable PaintSpec parsePaint(String raw, @Nullable Color localColor, boolean localColorIsRoot) {
        String s = raw.trim();
        if (s.equalsIgnoreCase("none")) {
            return null;
        }
        if (s.toLowerCase(Locale.ROOT).startsWith("url(")) {
            @Nullable
            String id = extractURLID(s);
            if (id != null) {
                @Nullable
                GradientDef grad = tree.resolveGradient(id, 0);
                if (grad != null) {
                    return new PaintSpec.Grad(grad);
                }
            }
            return null;
        }
        @Nullable
        ColorValue cv = SVGColorParser.parse(s);
        return switch (cv) {
            case ColorValue.Palette p -> new PaintSpec.Palette(p);
            case ColorValue.None ignored -> null;
            case ColorValue.CurrentColor ignored -> {
                if (!localColorIsRoot && localColor != null) {
                    yield new PaintSpec.Solid(localColor);
                }
                yield PaintSpec.CURRENT;
            }
            case ColorValue.Solid solid -> new PaintSpec.Solid(solid.color());
            case null -> null;
        };
    }

    /// Maps CSS `mix-blend-mode` strings onto {@link COLRCompositeMode}.
    static COLRCompositeMode parseBlendMode(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return COLRCompositeMode.SRC_OVER;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "multiply" -> COLRCompositeMode.MULTIPLY;
            case "screen" -> COLRCompositeMode.SCREEN;
            case "overlay" -> COLRCompositeMode.OVERLAY;
            case "darken" -> COLRCompositeMode.DARKEN;
            case "lighten" -> COLRCompositeMode.LIGHTEN;
            case "plus-lighter" -> COLRCompositeMode.PLUS;
            default -> COLRCompositeMode.SRC_OVER;
        };
    }
}
