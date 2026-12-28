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

package org.glavo.purefx.internal.font.fx;

import com.sun.javafx.geom.Area;
import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.RectBounds;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.color.COLRColorLine;
import org.glavo.purefx.internal.font.color.COLRCompositeMode;
import org.glavo.purefx.internal.font.color.COLRExtend;
import org.glavo.purefx.internal.geom.Affine;
import org.glavo.purefx.internal.geom.Color;
import org.glavo.purefx.internal.geom.Point;
import org.glavo.purefx.internal.geom.Rect;
import org.glavo.purefx.internal.svg.SVGDocument;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;

/// Collects transformed COLR and SVG clips before allocating the bounded image and its isolated layers.
final class ColorGlyph implements SVGDocument.Painter {
    private final FontFace face;
    private final ArrayDeque<Affine> transforms = new ArrayDeque<>();
    private final ArrayDeque<Path2D> clips = new ArrayDeque<>();
    private final ArrayList<Command> commands = new ArrayList<>();
    private final RectBounds bounds = new RectBounds();
    private int remaining = 1_000_000;

    private sealed interface Command {}

    private record Push(COLRCompositeMode mode, int opacity) implements Command {}

    private enum Pop implements Command {
        INSTANCE
    }

    private record Fill(Path2D clip, Affine inverse, COLRPaint paint) implements Command {}

    private record Layer(COLRCompositeMode mode, int opacity, int[] backdrop) {}

    private ColorGlyph(FontFace face, Affine transform) {
        this.face = face;
        transforms.push(transform);
    }

    private static int palette(FontFace face, Color foreground) {
        boolean lightText = .2126f * foreground.c0() + .7152f * foreground.c1() + .0722f * foreground.c2() > .5f;
        return face.selectColorPalette(lightText);
    }

    static ColorGlyph fromCOLR(FontFace face, int code, float size, Affine transform, Color foreground) {
        float scale = size / face.unitsPerEm();
        var glyph = new ColorGlyph(face, transform.multiply(Affine.scale(scale, -scale)));
        face.paintColorGlyph(code, palette(face, foreground), foreground, glyph);
        return glyph;
    }

    static ColorGlyph fromSVG(FontFace face, int code, float size, Affine transform, Color foreground) {
        var document = face.svgArtwork(code);
        if (document == null) {
            return null;
        }
        // SVG shares the baseline origin, but its positive Y axis points down.
        float scale = size / face.unitsPerEm();
        var glyph = new ColorGlyph(face, transform.multiply(Affine.scale(scale, scale)));
        document.paint(glyph, foreground, face.colorPalette(), palette(face, foreground));
        return glyph;
    }

    Path2D outline() {
        var path = new Path2D();
        for (Command command : commands) {
            if (command instanceof Fill fill)
                path.append(fill.clip, false);
        }
        return path;
    }

    @Override
    public void pushTransform(Affine transform) {
        transforms.push(transforms.element().multiply(transform));
    }

    @Override
    public void popTransform() {
        transforms.pop();
    }

    @Override
    public void pushClipGlyph(int code) {
        pushClip(PureGlyph.contour(face, code, face.unitsPerEm(), false));
    }

    @Override
    public void pushClipRect(Rect bounds) {
        pushClip(BitmapGlyph.rectangle(bounds));
    }

    @Override
    public void pushClip(Path2D path) {
        path.transform(GlyphMask.transform(transforms.element()));
        if (!clips.isEmpty()) {
            var area = new Area(path);
            area.intersect(new Area(clips.element()));
            path = new Path2D(area);
        }
        if ((remaining -= path.getNumCommands()) < 0)
            throw new IllegalArgumentException("Excessive color glyph clip complexity");
        clips.push(path);
    }

    @Override
    public void popClip() {
        clips.pop();
    }

    @Override
    public void pushLayer(COLRCompositeMode mode) {
        pushLayer(mode, 1);
    }

    @Override
    public void pushLayer(COLRCompositeMode mode, float opacity) {
        commands.add(new Push(mode, Math.round(opacity * 255)));
    }

    @Override
    public void popLayer() {
        commands.add(Pop.INSTANCE);
    }

    private void fill(COLRPaint paint) {
        if (clips.isEmpty() || clips.element().getNumCommands() == 0)
            return;
        Affine inverse = transforms.element().invert();
        if (inverse == null)
            return;
        var path = clips.element();
        if ((remaining -= path.getNumCommands()) < 0)
            throw new IllegalArgumentException("Excessive color glyph paint complexity");
        bounds.unionWith(path.getBounds());
        commands.add(new Fill(path, inverse, paint));
    }

    @Override
    public void fillSolid(Color color) {
        int value = COLRPaint.pack(color);
        fill((x, y) -> value);
    }

    @Override
    public void fillLinearGradient(Point a, Point b, Point axis, COLRExtend extend, COLRColorLine stops) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        double u = axis.x() - a.x(), v = axis.y() - a.y();
        double det = dx * v - dy * u;
        if (det == 0)
            return;
        fill(COLRPaint.gradient(stops, extend, (x, y) -> ((x - a.x()) * v - (y - a.y()) * u) / det));
    }

    @Override
    public void fillRadialGradient(Point a, float r0, Point b, float r1, COLRExtend extend, COLRColorLine stops) {
        double dx = b.x() - a.x(), dy = b.y() - a.y(), dr = r1 - r0;
        double k = dx * dx + dy * dy - dr * dr;
        fill(COLRPaint.gradient(stops, extend, (x, y) -> {
            double u = x - a.x(), v = y - a.y();
            double p = u * dx + v * dy + r0 * dr;
            double q = u * u + v * v - r0 * r0;
            // Solve |(u,v) - t*(dx,dy)| = r0 + t*dr, preferring the last positive-radius circle.
            if (k == 0) {
                double t = q / (2 * p);
                return r0 + t * dr >= 0 ? t : Double.NaN;
            }
            double root = Math.copySign(Math.sqrt(p * p - k * q), k);
            double t = (p + root) / k;
            if (r0 + t * dr < 0)
                t = (p - root) / k;
            return r0 + t * dr >= 0 ? t : Double.NaN;
        }));
    }

    @Override
    public void fillSweepGradient(Point center, float start, float end, COLRExtend extend, COLRColorLine stops) {
        if (start == end)
            return;
        fill(COLRPaint.gradient(stops, extend, (x, y) -> {
            double angle = Math.toDegrees(Math.atan2(y - center.y(), x - center.x()));
            return ((angle < 0 ? angle + 360 : angle) - start) / (end - start);
        }));
    }

    GlyphMask render() {
        if (!GlyphMask.fits(bounds))
            return GlyphMask.EMPTY;
        int left = (int) Math.floor(bounds.getMinX()), top = (int) Math.floor(bounds.getMinY());
        int width = (int) Math.ceil(bounds.getMaxX()) - left;
        int height = (int) Math.ceil(bounds.getMaxY()) - top;
        int[] target = new int[width * height];
        var layers = new ArrayDeque<Layer>();
        long budget = 64L << 20;
        for (Command command : commands) {
            switch (command) {
                case Push(var mode, var opacity) -> {
                    if ((long) target.length * (layers.size() + 2) > 16_777_216)
                        return GlyphMask.EMPTY;
                    if ((budget -= target.length) < 0)
                        return GlyphMask.EMPTY;
                    layers.push(new Layer(mode, opacity, target));
                    target = new int[target.length];
                }
                case Pop ignored -> {
                    var layer = layers.pop();
                    for (int i = 0; i < target.length; i++) {
                        int src = layer.opacity == 255 ? target[i] : COLRPaint.scale(target[i], layer.opacity);
                        layer.backdrop[i] = COLRPaint.blend(layer.mode, src, layer.backdrop[i]);
                    }
                    target = layer.backdrop;
                }
                case Fill(var path, var inverse, var paint) -> {
                    var mask = GlyphMask.coverage(path);
                    if ((budget -= mask.pixels().length) < 0)
                        return GlyphMask.EMPTY;
                    for (int y = 0; y < mask.height(); y++) {
                        int index = (mask.y() + y - top) * width + mask.x() - left;
                        for (int x = 0; x < mask.stride(); x++) {
                            int coverage = mask.pixels()[y * mask.stride() + x] & 255;
                            if (coverage == 0)
                                continue;
                            float u = mask.x() + x + .5f, v = mask.y() + y + .5f;
                            int src = paint.sample(inverse.m00() * u + inverse.m01() * v + inverse.m02(),
                                    inverse.m10() * u + inverse.m11() * v + inverse.m12());
                            target[index + x] = COLRPaint.over(COLRPaint.scale(src, coverage), target[index + x]);
                        }
                    }
                }
            }
        }
        byte[] bgra = new byte[target.length * 4];
        ByteBuffer.wrap(bgra).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(target);
        return new GlyphMask(left, top, width * 4, height, bgra);
    }
}
