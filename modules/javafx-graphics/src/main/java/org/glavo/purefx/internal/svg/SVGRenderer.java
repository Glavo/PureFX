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

import com.sun.javafx.geom.Path2D;
import org.glavo.purefx.internal.font.color.COLRColorLine;
import org.glavo.purefx.internal.font.color.COLRCompositeMode;
import org.glavo.purefx.internal.font.color.ColorPalette;
import org.glavo.purefx.internal.geom.Affine;
import org.glavo.purefx.internal.geom.Color;
import org.glavo.purefx.internal.geom.Point;
import org.glavo.purefx.internal.geom.Rect;
import org.glavo.purefx.internal.svg.SVGDocument.*;

/// Emits SVG geometry in design coordinates. Clips are fixed before gradient transforms are applied.
final class SVGRenderer {
    private final Painter painter;
    final Color foreground;
    final ColorPalette palette;
    final int paletteIndex;

    SVGRenderer(Painter painter, Color foreground, ColorPalette palette, int paletteIndex) {
        this.painter = painter;
        this.foreground = foreground;
        this.palette = palette;
        this.paletteIndex = paletteIndex;
    }

    private static Affine boundsTransform(Rect bounds) {
        return new Affine(bounds.width(), 0, bounds.x(), 0, bounds.height(), bounds.y());
    }

    void paint(SVGNode node) {
        if (node.opacity() == 0) {
            return;
        }
        ClipDef clip = node.clip();
        if (clip != null && (clip.path().getNumCommands() == 0
                || clip.objectBoundingBox() && node.objectBounds().isEmpty())) {
            return;
        }
        painter.pushTransform(node.transform());
        if (clip != null) {
            Affine tx = clip.transform();
            if (clip.objectBoundingBox()) {
                tx = boundsTransform(node.objectBounds()).multiply(tx);
            }
            painter.pushTransform(tx);
            painter.pushClip(clip.path().copy());
            painter.popTransform();
        }

        boolean layer = node.opacity() < 1 || node.blendMode() != COLRCompositeMode.SRC_OVER;
        if (layer) {
            painter.pushLayer(node.blendMode(), node.opacity());
        }
        switch (node) {
            case SVGGroup group -> group.children().forEach(this::paint);
            case SVGShape shape -> {
                if (shape.fill() != null && shape.fillOpacity() > 0) {
                    var path = shape.path().copy();
                    path.setWindingRule(shape.fillRule());
                    draw(path, shape.fill(), shape.fillOpacity(), shape.objectBounds());
                }
                if (shape.stroke() != null && shape.strokeStyle() != null && shape.strokeOpacity() > 0) {
                    var stroke = new Path2D(shape.strokeStyle().createStrokedShape(shape.path()));
                    draw(stroke, shape.stroke(), shape.strokeOpacity(), shape.objectBounds());
                }
            }
        }
        if (layer) {
            painter.popLayer();
        }
        if (clip != null) {
            painter.popClip();
        }
        painter.popTransform();
    }

    private static Color alpha(Color color, float opacity) {
        return opacity == 1 ? color
                : Color.of(color.space(), color.c0(), color.c1(), color.c2(), color.alpha() * opacity);
    }

    private void draw(Path2D path, PaintSpec spec, float opacity, Rect bounds) {
        painter.pushClip(path);
        switch (spec) {
            case PaintSpec.Current ignored -> painter.fillSolid(alpha(foreground, opacity));
            case PaintSpec.Palette entry -> painter.fillSolid(alpha(entry.value().resolve(this), opacity));
            case PaintSpec.Solid solid -> painter.fillSolid(alpha(solid.color(), opacity));
            case PaintSpec.Grad gradient -> gradient(gradient.gradient(), opacity, bounds);
        }
        painter.popClip();
    }

    private void gradient(GradientDef def, float opacity, Rect bounds) {
        if (def.stops().isEmpty() || def.objectBoundingBox() && bounds.isEmpty()) {
            return;
        }
        var stops = new COLRColorLine() {
            @Override
            public int stopCount() {
                return def.stops().size();
            }

            @Override
            public float stopOffset(int index) {
                return Math.clamp(def.stops().get(index).offset(), 0, 1);
            }

            @Override
            public Color stopColor(int index) {
                StopDef stop = def.stops().get(index);
                Color color = stop.palette() != null ? stop.palette().resolve(SVGRenderer.this)
                        : stop.usesCurrentColor() ? foreground : stop.color();
                return alpha(color == null ? Color.BLACK : color, opacity * stop.opacity());
            }
        };
        if (stops.stopCount() == 1 || (def.radial() ? def.r() <= 0 : def.x1() == def.x2() && def.y1() == def.y2())) {
            painter.fillSolid(stops.stopColor(stops.stopCount() - 1));
            return;
        }
        Affine tx = def.transform();
        if (def.objectBoundingBox()) {
            tx = boundsTransform(bounds).multiply(tx);
        }
        painter.pushTransform(tx);
        if (def.radial()) {
            Point center = new Point(def.cx(), def.cy());
            painter.fillRadialGradient(center, 0, center, def.r(), def.spread(), stops);
        } else {
            Point start = new Point(def.x1(), def.y1());
            Point end = new Point(def.x2(), def.y2());
            Point axis = new Point(def.x1() - (def.y2() - def.y1()), def.y1() + (def.x2() - def.x1()));
            painter.fillLinearGradient(start, end, axis, def.spread(), stops);
        }
        painter.popTransform();
    }
}
