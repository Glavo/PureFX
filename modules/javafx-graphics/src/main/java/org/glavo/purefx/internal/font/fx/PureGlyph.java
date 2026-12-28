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

public final class PureGlyph implements Glyph {
    private static final boolean BGR = "bgr".equalsIgnoreCase(System.getProperty("prism.lcdorder"));
    private static final ThreadLocal<GlyphOutlineScratch> SCRATCH = ThreadLocal.withInitial(GlyphOutlineScratch::new);
    private final PureFontStrike strike;
    private final int code;
    private final boolean color;
    private final int phases;
    private GlyphMask[] cache;
    private int originX, originY, width, height;

    PureGlyph(PureFontStrike strike, int code, int phases) {
        this.strike = strike;
        this.code = code;
        this.phases = phases;
        color = strike.getFontResource().isColorGlyph(code);
    }

    private static final class Outline extends Path2D implements GlyphOutlineSink {
        @Override
        public void cubicTo(float cx, float cy, float dx, float dy, float x, float y) {
            curveTo(cx, cy, dx, dy, x, y);
        }
    }

    static Path2D contour(FontFace face, int code, float size, boolean flipY) {
        var path = new Outline();
        if (face.hasTrueTypeOutlines() || face.hasCFFOutlines()) {
            face.emitOutline(code, size, flipY, path);
        }
        return path;
    }

    public static Path2D outline(FontFace face, int code, float size) {
        if (code < 0 || code >= face.glyphCount() || !(size > 0 && Float.isFinite(size))) {
            return new Path2D();
        }
        try {
            if (face.hasColorGlyph(code)) {
                var path = COLRGlyph.read(face, code, size, Affine.IDENTITY).outline();
                if (path.getNumCommands() != 0)
                    return path;
            }
            if (face.hasBitmapGlyph(code)) {
                var bitmap = face.findBitmapGlyph(code, size);
                if (bitmap != null)
                    return BitmapGlyph.outline(face, bitmap, size);
            }
        } catch (FontException | IllegalArgumentException ignored) {
            // A broken optional color table can still have a usable monochrome outline.
        }
        return contour(face, code, size, true);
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
    public synchronized byte[] getPixelData(int subPixel) {
        int phase = Math.floorMod(subPixel, phases);
        if (cache == null)
            cache = new GlyphMask[phases];
        GlyphMask current = cache[phase];
        if (current == null) {
            current = rasterize((float) phase / phases);
            // Large glyphs are already cached by the rendering pipeline.
            if (current.pixels().length <= 4096)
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
            var path = new Outline();
            try {
                var mode = OutlineHinting.NONE;
                if (ppem <= 32 && face.shouldGridFit(ppem)) {
                    mode = face.hasNativeHints() ? OutlineHinting.SMOOTH : OutlineHinting.AUTO_LIGHT;
                }
                face.emitRasterOutline(code, ppem, mode, path, SCRATCH.get());
                if (transform.m02() != 0) {
                    path.transform(BaseTransform.getTranslateInstance(transform.m02(), 0));
                }
                return path;
            } catch (FontException ignored) {
                // A malformed hint table need not invalidate the design outline.
            }
        }
        Path2D path = contour(face, code, size, true);
        path.transform(GlyphMask.transform(transform));
        if (upright && ppem <= 32 && GlyphMask.fits(path.getBounds())) {
            return VerticalAutoHinter.fit(path, face.metrics(), ppem);
        }
        return path;
    }

    private GlyphMask rasterize(float phase) {
        FontFace face = strike.getFontResource().face();
        float size = strike.getSize();
        if (code < 0 || code >= face.glyphCount() || !(size > 0 && Float.isFinite(size))) {
            return GlyphMask.EMPTY;
        }
        var tx = strike.getTransform();
        var transform = new Affine((float) tx.getMxx(), (float) tx.getMxy(), phase,
                (float) tx.getMyx(), (float) tx.getMyy(), 0);
        if (color) {
            try {
                if (face.hasColorGlyph(code)) {
                    var result = COLRGlyph.read(face, code, size, transform).render();
                    if (result != GlyphMask.EMPTY)
                        return result;
                }
                if (face.hasBitmapGlyph(code)) {
                    var result = BitmapGlyph.render(face, code, size, transform);
                    if (result != GlyphMask.EMPTY)
                        return result;
                }
            } catch (FontException | IllegalArgumentException ignored) {
                // Keep the BGRA texture format when falling back to the base contour.
            }
        }
        Path2D path = rasterOutline(face, size, transform);
        if (!GlyphMask.fits(path.getBounds()))
            return GlyphMask.EMPTY;
        if (isLCDGlyph())
            return GlyphMask.lcd(path, BGR);
        GlyphMask mask = GlyphMask.coverage(path);
        return color ? mask.asBlack() : mask;
    }
}
