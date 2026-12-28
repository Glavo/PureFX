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

import com.sun.javafx.geom.Path2D;
import com.sun.javafx.iio.png.PNGImageLoader2;
import com.sun.prism.Image;
import javafx.scene.image.PixelFormat;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.TableTag;
import org.glavo.purefx.internal.font.color.GlyphBitmap;
import org.glavo.purefx.internal.font.color.GlyphBitmapFormat;
import org.glavo.purefx.internal.geom.Affine;
import org.glavo.purefx.internal.geom.Rect;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;

final class BitmapGlyph {
    private BitmapGlyph() {}

    private static Rect placement(FontFace face, GlyphBitmap bitmap, float size) {
        float scale = size / bitmap.ppem();
        // sbix bearings locate the lower left corner, CBDT bearings the upper left.
        boolean sbix = face.hasTable(TableTag.SBIX) && (!face.hasTable(TableTag.CBDT)
                || face.tableData(TableTag.SBIX).asOverlappingSlice(bitmap.data()).isPresent());
        float top = -bitmap.originOffsetY() - (sbix ? bitmap.height() : 0);
        return new Rect(bitmap.originOffsetX() * scale, top * scale,
                bitmap.width() * scale, bitmap.height() * scale);
    }

    static Path2D outline(FontFace face, GlyphBitmap bitmap, float size) {
        return rectangle(placement(face, bitmap, size));
    }

    static Path2D rectangle(Rect r) {
        var path = new Path2D();
        path.moveTo(r.x(), r.y());
        path.lineTo(r.maxX(), r.y());
        path.lineTo(r.maxX(), r.maxY());
        path.lineTo(r.x(), r.maxY());
        path.closePath();
        return path;
    }

    private static byte[] decode(GlyphBitmap bitmap) throws IOException {
        int w = bitmap.width(), h = bitmap.height();
        if (bitmap.format() != GlyphBitmapFormat.PNG || w <= 0 || h <= 0 || (long) w * h > 4_194_304
                || bitmap.data().byteSize() < 24 || bitmap.data().byteSize() > 16_777_216)
            return null;
        ByteBuffer header = bitmap.data().asByteBuffer();
        if (header.getInt(16) != w || header.getInt(20) != h)
            return null;
        byte[] png = bitmap.data().toArray(ValueLayout.JAVA_BYTE);
        var loader = new PNGImageLoader2(new ByteArrayInputStream(png));
        try {
            var frame = loader.load(0, 0, 0, false, false, 1, 1);
            if (frame == null || frame.getWidth() != w || frame.getHeight() != h)
                return null;
            byte[] pixels = new byte[w * h * 4];
            Image.convertImageFrame(frame).getPixels(0, 0, w, h, PixelFormat.getByteBgraPreInstance(), pixels, 0,
                    w * 4);
            return pixels;
        } finally {
            loader.dispose();
        }
    }

    static GlyphMask render(FontFace face, int code, float size, Affine transform) {
        float ppem = (float) Math.hypot(transform.m01(), transform.m11()) * size;
        if (!(ppem > 0))
            return GlyphMask.EMPTY;
        GlyphBitmap bitmap = face.findBitmapGlyph(code, ppem);
        if (bitmap == null)
            return GlyphMask.EMPTY;
        Rect position = placement(face, bitmap, size);
        Path2D path = rectangle(position);
        path.transform(GlyphMask.transform(transform));
        var box = path.getBounds();
        Affine inverse = transform.invert();
        if (inverse == null || !GlyphMask.fits(box))
            return GlyphMask.EMPTY;

        byte[] source;
        try {
            source = decode(bitmap);
        } catch (IOException | IndexOutOfBoundsException e) {
            return GlyphMask.EMPTY;
        }
        if (source == null)
            return GlyphMask.EMPTY;
        int left = (int) Math.floor(box.getMinX()), top = (int) Math.floor(box.getMinY());
        int width = (int) Math.ceil(box.getMaxX()) - left, height = (int) Math.ceil(box.getMaxY()) - top;
        byte[] pixels = new byte[width * height * 4];
        float scale = bitmap.ppem() / size;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                float u = left + x + .5f, v = top + y + .5f;
                float sx = (inverse.m00() * u + inverse.m01() * v + inverse.m02() - position.x()) * scale;
                float sy = (inverse.m10() * u + inverse.m11() * v + inverse.m12() - position.y()) * scale;
                if (sx < 0 || sy < 0 || sx >= bitmap.width() || sy >= bitmap.height())
                    continue;
                sx = Math.max(0, sx - .5f);
                sy = Math.max(0, sy - .5f);
                int a = 4 * ((int) sy * bitmap.width() + (int) sx);
                int b = (int) sx + 1 < bitmap.width() ? a + 4 : a;
                int row = (int) sy + 1 < bitmap.height() ? bitmap.width() * 4 : 0;
                float fx = sx - (int) sx, fy = sy - (int) sy;
                for (int c = 0; c < 4; c++) {
                    float p = (source[a + c] & 255) * (1 - fx) + (source[b + c] & 255) * fx;
                    float q = (source[a + row + c] & 255) * (1 - fx) + (source[b + row + c] & 255) * fx;
                    pixels[4 * (y * width + x) + c] = (byte) Math.round(p * (1 - fy) + q * fy);
                }
            }
        }
        return new GlyphMask(left, top, width * 4, height, pixels);
    }
}
