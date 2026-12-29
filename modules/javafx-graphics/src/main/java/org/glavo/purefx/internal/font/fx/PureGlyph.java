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

import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.Glyph;
import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Shape;
import com.sun.javafx.geom.transform.BaseTransform;
import org.glavo.purefx.internal.font.FontException;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.GlyphOutlineScratch;
import org.glavo.purefx.internal.font.GlyphOutlineSink;
import org.glavo.purefx.internal.font.OutlineHinting;
import org.glavo.purefx.internal.geom.Affine;
import org.glavo.purefx.internal.geom.Color;
import org.glavo.purefx.internal.svg.SVGException;

import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class PureGlyph implements Glyph {
    private static final boolean BGR = "bgr".equalsIgnoreCase(System.getProperty("prism.lcdorder"));
    private static final ThreadLocal<GlyphOutlineScratch> SCRATCH = ThreadLocal.withInitial(GlyphOutlineScratch::new);
    private static final ThreadLocal<GlyphCoverage> COVERAGE = ThreadLocal.withInitial(GlyphCoverage::new);
    private final PureFontStrike strike;
    private final int code;
    private final boolean color;
    private final int phases;
    private GlyphMask[] cache;
    private Path2D baseOutline;
    private com.sun.prism.paint.Color cachedForeground;
    private int originX, originY, width, height;

    PureGlyph(PureFontStrike strike, int code, int phases) {
        this.strike = strike;
        this.code = code;
        color = strike.getFontResource().isColorGlyph(code);
        this.phases = color ? 1 : phases;
    }

    private static class Outline extends Path2D implements GlyphOutlineSink {
        @Override
        public void cubicTo(float cx, float cy, float dx, float dy, float x, float y) {
            curveTo(cx, cy, dx, dy, x, y);
        }
    }

    private static final class RasterOutline extends Outline {
        private boolean overlap;

        @Override
        public void overlappingContours() {
            overlap = true;
        }
    }

    static Path2D contour(FontFace face, int code, float size, boolean flipY) {
        var path = new Outline();
        if (face.hasTrueTypeOutlines() || face.hasCFFOutlines()) {
            face.emitOutline(code, size, flipY, path, SCRATCH.get());
        }
        return path;
    }

    public static Path2D outline(FontFace face, int code, float size) {
        if (code < 0 || code >= face.glyphCount() || !(size > 0 && Float.isFinite(size))) {
            return new Path2D();
        }
        if (face.hasColorArtwork(code)) {
            var path = artwork(face, code, size, Affine.IDENTITY, Color.BLACK, ColorGlyph::outline,
                    outline -> outline.getNumCommands() > 0, () -> {
                        var bitmap = face.findBitmapGlyph(code, size);
                        return bitmap == null ? null : BitmapGlyph.outline(face, bitmap, size);
                    });
            if (path != null) {
                return path;
            }
        }
        return contour(face, code, size, true);
    }

    // Both vector outlines and device masks must try each optional representation independently.
    private static <T> T artwork(FontFace face, int code, float size, Affine tx, Color foreground,
            Function<ColorGlyph, T> render, Predicate<T> valid,
            Supplier<T> bitmap) {
        try {
            if (face.hasColorGlyph(code)) {
                T result = render.apply(ColorGlyph.fromCOLR(face, code, size, tx, foreground));
                if (valid.test(result)) {
                    return result;
                }
            }
        } catch (FontException | IllegalArgumentException ignored) {
            // A malformed COLR graph may have an independent SVG representation.
        }
        try {
            if (face.hasSVGOutlines()) {
                var glyph = ColorGlyph.fromSVG(face, code, size, tx, foreground);
                if (glyph != null) {
                    T result = render.apply(glyph);
                    if (valid.test(result)) {
                        return result;
                    }
                }
            }
        } catch (FontException | SVGException | IllegalArgumentException ignored) {
            // Unsupported SVG artwork may have a bitmap strike.
        }
        try {
            return face.hasBitmapGlyph(code) ? bitmap.get() : null;
        } catch (FontException | IllegalArgumentException ignored) {
            // Fall back to the base contour.
        }
        return null;
    }

    public static RectBounds bounds(FontFace face, int code, float size) {
        var path = outline(face, code, size);
        if (path.getNumCommands() == 0)
            return new RectBounds(0, 0, 0, 0);
        float[] box = { Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY };
        Shape.accumulate(box, path, BaseTransform.IDENTITY_TRANSFORM);
        return new RectBounds(box[0], box[1], box[2], box[3]);
    }

    @Override
    public int getGlyphCode() {
        return code;
    }

    @Override
    public RectBounds getBBox() {
        return bounds(strike.getFontResource().face(), code, strike.getSize());
    }

    @Override
    public Path2D getShape() {
        return strike.createGlyphOutline(code);
    }

    @Override
    public float getAdvance() {
        return strike.getFontResource().getAdvance(code, strike.getSize());
    }

    @Override
    public float getPixelXAdvance() {
        return (float) (getAdvance() * strike.getTransform().getMxx());
    }

    @Override
    public float getPixelYAdvance() {
        return (float) (getAdvance() * strike.getTransform().getMyx());
    }

    @Override
    public boolean isLCDGlyph() {
        return !color && strike.getAAMode() == FontResource.AA_LCD;
    }

    @Override
    public int getWidth() {
        return width;
    }

    @Override
    public int getHeight() {
        return height;
    }

    @Override
    public int getOriginX() {
        return originX;
    }

    @Override
    public int getOriginY() {
        return originY;
    }

    @Override
    public byte[] getPixelData() {
        return getPixelData(0);
    }

    @Override
    public byte[] getPixelData(int subPixel) {
        return getPixelData(subPixel, com.sun.prism.paint.Color.BLACK);
    }

    @Override
    public synchronized byte[] getPixelData(int subPixel, com.sun.prism.paint.Color foreground) {
        if (color && !foreground.equals(cachedForeground)) {
            cachedForeground = foreground;
            cache = null;
        }
        int phase = Math.floorMod(subPixel, phases);
        if (cache == null)
            cache = new GlyphMask[phases];
        GlyphMask current = cache[phase];
        if (current == null) {
            current = rasterize((float) phase / phases, foreground);
            // Large glyphs are already cached by the rendering pipeline; allow larger color emoji bitmaps.
            int limit = color ? 65536 : 4096;
            if (current.pixels().length <= limit)
                cache[phase] = current;
        }
        originX = current.x();
        originY = current.y();
        width = current.stride();
        height = current.height();
        return current.pixels();
    }

    // Fit only device masks. Layout, vector outlines and advances stay in design space.
    private Path2D rasterOutline(FontFace face, float size, Affine transform) {
        float ppem = size * transform.m11();
        boolean upright = transform.m01() == 0 && transform.m10() == 0 && ppem > 0;
        if (upright && transform.m00() == transform.m11() && ppem <= 128
                && (face.hasTrueTypeOutlines() || face.hasCFFOutlines())) {
            var path = new RasterOutline();
            try {
                var mode = OutlineHinting.NONE;
                if (ppem <= 32 && face.shouldGridFit(ppem)) {
                    mode = face.hasNativeHints() ? OutlineHinting.SMOOTH : OutlineHinting.AUTO_LIGHT;
                }
                face.emitRasterOutline(code, ppem, mode, path, SCRATCH.get());
                return path;
            } catch (FontException ignored) {
                // A malformed hint table need not invalidate the design outline.
            }
        }
        Path2D path = contour(face, code, size, true);
        path.transform(GlyphMask.transform(new Affine(transform.m00(), transform.m01(), 0,
                transform.m10(), transform.m11(), 0)));
        if (upright && ppem <= 32 && GlyphMask.fits(path.getBounds())) {
            path = VerticalAutoHinter.fit(path, face.metrics(), ppem);
        }
        return path;
    }

    private GlyphMask rasterize(float phase, com.sun.prism.paint.Color paint) {
        FontFace face = strike.getFontResource().face();
        float size = strike.getSize();
        if (code < 0 || code >= face.glyphCount() || !(size > 0 && Float.isFinite(size))) {
            return GlyphMask.EMPTY;
        }
        var tx = strike.getTransform();
        var transform = new Affine((float) tx.getMxx(), (float) tx.getMxy(), phase,
                (float) tx.getMyx(), (float) tx.getMyy(), 0);
        if (color) {
            var foreground = Color.srgb(paint.getRed(), paint.getGreen(), paint.getBlue(), paint.getAlpha());
            var mask = artwork(face, code, size, transform, foreground, ColorGlyph::render,
                    result -> result != GlyphMask.EMPTY, () -> BitmapGlyph.render(face, code, size, transform));
            if (mask != null && mask != GlyphMask.EMPTY) {
                return mask;
            }
        }
        Path2D path = baseOutline;
        if (path == null) {
            path = rasterOutline(face, size, transform);
            if (phases > 1) {
                baseOutline = path;
            }
        }
        if (!GlyphMask.fits(path.getBounds())) {
            return GlyphMask.EMPTY;
        }
        boolean lcd = isLCDGlyph();
        GlyphMask mask = null;
        if (path instanceof RasterOutline outline) {
            mask = COVERAGE.get().rasterize(outline, phase, outline.overlap, lcd, BGR);
        }
        if (mask == null) {
            // The generic LCD rasterizer scales its input in place.
            if (path == baseOutline && (phase != 0 || lcd)) {
                path = new Path2D(path);
            }
            if (phase != 0) {
                path.transform(BaseTransform.getTranslateInstance(phase, 0));
            }
            mask = lcd ? GlyphMask.lcd(path, BGR) : GlyphMask.coverage(path);
        }
        return color ? mask.tinted(paint.getIntArgbPre()) : mask;
    }
}
