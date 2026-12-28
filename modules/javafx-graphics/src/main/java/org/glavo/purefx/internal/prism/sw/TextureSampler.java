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

package org.glavo.purefx.internal.prism.sw;

import com.sun.prism.Texture.WrapMode;

/// Coordinates refer to pixel edges. Bilinear and cubic kernels are centered on texels.
final class TextureSampler {
    int[] pixels;
    byte[] mask;
    int stride, width, height;
    int offsetX, offsetY;
    boolean aligned;
    private boolean linear, cubic, repeat, zero;
    private double scaleX, scaleY;

    void set(PureSWTexture texture, Object data, double footprintX, double footprintY) {
        width = texture.getContentWidth();
        height = texture.getContentHeight();
        stride = texture.getPhysicalWidth();
        pixels = data instanceof int[] ints ? ints : null;
        mask = data instanceof byte[] bytes ? bytes : null;
        linear = texture.getLinearFiltering();
        WrapMode mode = texture.getWrapMode();
        repeat = mode == WrapMode.REPEAT || mode == WrapMode.REPEAT_SIMULATED;
        zero = mode == WrapMode.CLAMP_TO_ZERO || mode == WrapMode.CLAMP_TO_ZERO_SIMULATED;
        cubic = linear && pixels != null && Math.max(footprintX, footprintY) > 1.001;
        scaleX = scaleY = 1;
        aligned = false;
        if (cubic && (footprintX >= 2 || footprintY >= 2)) {
            int w = Math.max(1, width / Math.max(1, (int) footprintX));
            int h = Math.max(1, height / Math.max(1, (int) footprintY));
            pixels = texture.reduce(pixels, w, h);
            scaleX = (double) w / width;
            scaleY = (double) h / height;
            stride = width = w;
            height = h;
        }
    }

    void setRepeat(int[] data, int width, int height) {
        pixels = data;
        stride = this.width = width;
        this.height = height;
        linear = repeat = true;
        cubic = zero = false;
        scaleX = scaleY = 1;
    }

    void release() {
        pixels = null;
        mask = null;
    }

    private int pixel(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height) {
            if (zero)
                return 0;
            if (repeat) {
                x = Math.floorMod(x, width);
                y = Math.floorMod(y, height);
            } else {
                x = Math.clamp(x, 0, width - 1);
                y = Math.clamp(y, 0, height - 1);
            }
        }
        int pos = y * stride + x;
        return pixels == null ? (mask[pos] & 255) * 0x01010101 : pixels[pos];
    }

    int sample(double x, double y) {
        if (!linear)
            return pixel((int) Math.floor(x), (int) Math.floor(y));
        x = x * scaleX - .5;
        y = y * scaleY - .5;
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double u = x - ix, v = y - iy;
        if (u == 0 && v == 0)
            return pixel(ix, iy);
        if (cubic) {
            return cubic(row(ix, iy - 1, u), row(ix, iy, u), row(ix, iy + 1, u), row(ix, iy + 2, u), v);
        }
        int t = (int) (u * 256 + .5);
        return ARGB.lerp(ARGB.lerp(pixel(ix, iy), pixel(ix + 1, iy), t),
                ARGB.lerp(pixel(ix, iy + 1), pixel(ix + 1, iy + 1), t), (int) (v * 256 + .5));
    }

    private int row(int x, int y, double u) {
        return cubic(pixel(x - 1, y), pixel(x, y), pixel(x + 1, y), pixel(x + 2, y), u);
    }

    private static int cubic(int a, int b, int c, int d, double t) {
        int alpha = channel(a, b, c, d, 24, t, 255);
        return alpha << 24 | channel(a, b, c, d, 16, t, alpha) << 16
                | channel(a, b, c, d, 8, t, alpha) << 8 | channel(a, b, c, d, 0, t, alpha);
    }

    private static int channel(int a, int b, int c, int d, int shift, double t, int max) {
        a = a >>> shift & 255;
        b = b >>> shift & 255;
        c = c >>> shift & 255;
        d = d >>> shift & 255;
        return Math.clamp((int) (b + .5 + .5 * t * (c - a + t * (2 * a - 5 * b + 4 * c - d
                + t * (3 * (b - c) + d - a)))), 0, max);
    }

    static void area(int[] src, int stride, int width, int height, int[] dst, int w, int h) {
        for (int y = 0; y < h; y++) {
            int top = y * height / h, bottom = (y + 1) * height / h;
            for (int x = 0; x < w; x++) {
                int left = x * width / w, right = (x + 1) * width / w;
                long a = 0, r = 0, g = 0, b = 0;
                for (int j = top; j < bottom; j++) {
                    for (int i = left; i < right; i++) {
                        int pixel = src[j * stride + i];
                        a += pixel >>> 24;
                        r += pixel >> 16 & 255;
                        g += pixel >> 8 & 255;
                        b += pixel & 255;
                    }
                }
                int n = (bottom - top) * (right - left);
                dst[y * w + x] = (int) ((a + n / 2) / n) << 24 | (int) ((r + n / 2) / n) << 16
                        | (int) ((g + n / 2) / n) << 8 | (int) ((b + n / 2) / n);
            }
        }
    }
}
