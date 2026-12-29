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
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.impl.shape.ShapeUtil;
import org.glavo.purefx.internal.geom.Affine;

/// Pixel origins and byte strides follow the Prism glyph texture contract.
record GlyphMask(int x, int y, int stride, int height, byte[] pixels) {
    static final GlyphMask EMPTY = new GlyphMask(0, 0, 0, 0, new byte[0]);

    static BaseTransform transform(Affine t) {
        return BaseTransform.getInstance(t.m00(), t.m10(), t.m01(), t.m11(), t.m02(), t.m12());
    }

    static boolean fits(RectBounds box) {
        return box.getWidth() > 0 && box.getHeight() > 0
                && box.getWidth() <= 8192 && box.getHeight() <= 8192
                && box.getWidth() * box.getHeight() <= 4_194_304
                && Math.abs(box.getMinX()) < 1_000_000 && Math.abs(box.getMinY()) < 1_000_000;
    }

    static GlyphMask coverage(Path2D path) {
        RectBounds bounds = path.getBounds();
        if (!fits(bounds))
            return EMPTY;
        return coverage(path, bounds);
    }

    static GlyphMask coverage(Path2D path, RectBounds bounds) {
        var mask = ShapeUtil.rasterizeShape(path, null, bounds, BaseTransform.IDENTITY_TRANSFORM, true, true);
        int width = mask.getWidth();
        int height = mask.getHeight();
        // Marlin recycles the coverage buffer on the next rasterization.
        byte[] pixels = new byte[width * height];
        mask.getMaskBuffer().get(0, pixels);
        if (pixels.length == 1 && pixels[0] == 0)
            return EMPTY;
        return new GlyphMask(mask.getOriginX(), mask.getOriginY(), width, height, pixels);
    }

    static GlyphMask lcd(Path2D path, boolean bgr) {
        path.transform(BaseTransform.getScaleInstance(3, 1));
        var maskData = ShapeUtil.rasterizeShape(path, null, path.getBounds(),
                BaseTransform.IDENTITY_TRANSFORM, true, true);
        int mw = maskData.getWidth();
        int mh = maskData.getHeight();
        if (mw == 1 && mh == 1 && maskData.getMaskBuffer().get(0) == 0)
            return EMPTY;
        int mx = maskData.getOriginX();
        int my = maskData.getOriginY();
        var src = maskData.getMaskBuffer();
        // Include one filter tap on either side and align to whole device pixels.
        int left = Math.floorDiv(mx - 1, 3);
        int right = Math.ceilDiv(mx + mw + 1, 3);
        int stride = 3 * (right - left);
        byte[] output = new byte[stride * mh];
        for (int y = 0; y < mh; y++) {
            int row = y * mw;
            int offset = mx - 3 * left;
            int prev = 0, value = 0;
            for (int i = -1; i <= mw; i++) {
                int next = i + 1 >= mw ? 0 : src.get(row + i + 1) & 255;
                int x = i + offset;
                if (bgr)
                    x += 2 - 2 * (x % 3);
                output[y * stride + x] = (byte) ((prev + 2 * value + next + 2) >>> 2);
                prev = value;
                value = next;
            }
        }
        return new GlyphMask(left, my, stride, mh, output);
    }

    GlyphMask tinted(int foreground) {
        if (this == EMPTY)
            return EMPTY;
        byte[] bgra = new byte[pixels.length * 4];
        for (int i = 0; i < pixels.length; i++) {
            int argb = COLRPaint.scale(foreground, pixels[i] & 255);
            bgra[i * 4] = (byte) argb;
            bgra[i * 4 + 1] = (byte) (argb >>> 8);
            bgra[i * 4 + 2] = (byte) (argb >>> 16);
            bgra[i * 4 + 3] = (byte) (argb >>> 24);
        }
        return new GlyphMask(x, y, stride * 4, height, bgra);
    }
}
