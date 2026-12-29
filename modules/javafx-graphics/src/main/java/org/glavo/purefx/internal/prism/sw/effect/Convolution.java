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

package org.glavo.purefx.internal.prism.sw.effect;

import com.sun.scenario.effect.Color4f;
import com.sun.scenario.effect.impl.state.LinearConvolveRenderState;
import org.glavo.purefx.internal.prism.sw.PureRasterWorkers;

import java.nio.FloatBuffer;
import java.util.Arrays;

/** Reusable single-pass convolution for a render-thread-owned Decora peer. */
public final class Convolution implements PureRasterWorkers.Task {
    private static final int TILE = 32;
    private static final int PARALLEL_TILES = 64;
    private static final ThreadLocal<int[]> BOX_SCRATCH = ThreadLocal.withInitial(() -> new int[TILE * 4]);
    private static final ThreadLocal<float[]> WEIGHT_SCRATCH = ThreadLocal.withInitial(() -> new float[TILE * 4]);

    private final float[] weights = new float[LinearConvolveRenderState.MAX_COMPILED_KERNEL_SIZE];
    private int[] src;
    private int[] dst;
    private int srcWidth;
    private int srcHeight;
    private int srcStride;
    private int dstWidth;
    private int dstHeight;
    private int dstStride;
    private int originX;
    private int originY;
    private int kernel;
    private boolean horizontal;
    private boolean box;
    private boolean shadow;
    private float red;
    private float green;
    private float blue;
    private float alpha;
    private int redScale;
    private int greenScale;
    private int blueScale;
    private int alphaScale;
    private int shadowPixel;
    private int columns;
    private int rows;

    /** Expands the filtered dimension by kernel - 1, treating out-of-bounds samples as transparent. */
    public void box(int[] src, int srcWidth, int srcHeight, int srcStride,
            int[] dst, int dstStride, boolean horizontal, int kernel, Color4f color) {
        this.box = true;
        this.dstWidth = horizontal ? srcWidth + kernel - 1 : srcWidth;
        this.dstHeight = horizontal ? srcHeight : srcHeight + kernel - 1;
        apply(src, srcWidth, srcHeight, srcStride, dst, dstStride, horizontal, kernel, color);
    }

    /** The destination origin is in source pixels relative to the unpadded source rectangle. */
    public void weighted(int[] src, int srcWidth, int srcHeight, int srcStride,
            int[] dst, int dstWidth, int dstHeight, int dstStride, int originX, int originY,
            boolean horizontal, FloatBuffer coefficients, int kernel, Color4f color) {
        this.box = false;
        this.dstWidth = dstWidth;
        this.dstHeight = dstHeight;
        this.originX = originX;
        this.originY = originY;
        coefficients.get(0, weights, 0, kernel);
        apply(src, srcWidth, srcHeight, srcStride, dst, dstStride, horizontal, kernel, color);
    }

    private void apply(int[] src, int srcWidth, int srcHeight, int srcStride, int[] dst, int dstStride,
            boolean horizontal, int kernel, Color4f color) {
        this.src = src;
        this.srcWidth = srcWidth;
        this.srcHeight = srcHeight;
        this.srcStride = srcStride;
        this.dst = dst;
        this.dstStride = dstStride;
        this.horizontal = horizontal;
        this.kernel = kernel;
        shadow = color != null;
        if (shadow) {
            alpha = color.getAlpha();
            red = color.getRed() * alpha;
            green = color.getGreen() * alpha;
            blue = color.getBlue() * alpha;
            if (box) {
                int scale = Integer.MAX_VALUE / (kernel * 255);
                redScale = (int) (red * scale);
                greenScale = (int) (green * scale);
                blueScale = (int) (blue * scale);
                alphaScale = (int) (alpha * scale);
                shadowPixel = tint(255);
            }
        }
        columns = Math.ceilDiv(dstWidth, TILE);
        rows = Math.ceilDiv(dstHeight, TILE);
        try {
            // Group tiles along the box pass axis so each running sum crosses tile boundaries.
            int tasks = box ? (horizontal ? rows : columns) : rows * columns;
            if (tasks > 1 && rows * columns >= PARALLEL_TILES) {
                PureRasterWorkers.run(tasks, this);
            } else {
                for (int i = 0; i < tasks; i++) {
                    run(i);
                }
            }
        } finally {
            this.src = null;
            this.dst = null;
        }
    }

    @Override
    public void run(int index) {
        if (box) {
            int first = index * TILE;
            int scale = Integer.MAX_VALUE / (kernel * 255);
            if (horizontal) {
                int last = Math.min(first + TILE, srcHeight);
                if (shadow) {
                    for (int row = first; row < last; row++)
                        boxRowShadow(row * srcStride, row * dstStride, srcWidth);
                } else {
                    for (int row = first; row < last; row++)
                        boxRowBlur(row * srcStride, row * dstStride, srcWidth, scale);
                }
            } else {
                int last = Math.min(first + TILE, srcWidth);
                if (shadow)
                    boxVerticalShadow(first, last);
                else
                    boxVerticalBlur(first, last, scale);
            }
        } else {
            int x = index % columns * TILE;
            int y = index / columns * TILE;
            weightedTile(x, y, Math.min(x + TILE, dstWidth), Math.min(y + TILE, dstHeight));
        }
    }

    private void boxRowShadow(int source, int destination, int size) {
        int a = 0;
        int fullAlpha = kernel * 255;
        int total = size + kernel - 1;
        int rampUpEnd = Math.min(kernel, size);
        int midEnd = Math.max(kernel, size);
        for (int i = 0; i < rampUpEnd; i++) {
            a += src[source + i] >>> 24;
            dst[destination++] = shadowColor(a, fullAlpha);
        }
        if (size >= kernel) {
            for (int i = rampUpEnd; i < midEnd; i++) {
                a += (src[source + i] >>> 24) - (src[source + i - kernel] >>> 24);
                dst[destination++] = shadowColor(a, fullAlpha);
            }
        } else {
            int steady = shadowColor(a, fullAlpha);
            Arrays.fill(dst, destination, destination + (midEnd - rampUpEnd), steady);
            destination += midEnd - rampUpEnd;
        }
        for (int i = midEnd; i < total; i++) {
            a -= src[source + i - kernel] >>> 24;
            dst[destination++] = shadowColor(a, fullAlpha);
        }
    }

    private void boxRowBlur(int source, int destination, int size, int scale) {
        int a = 0, r = 0, g = 0, b = 0;
        int total = size + kernel - 1;
        int rampUpEnd = Math.min(kernel, size);
        int midEnd = Math.max(kernel, size);
        for (int i = 0; i < rampUpEnd; i++) {
            int entering = src[source + i];
            a += entering >>> 24;
            r += (entering >>> 16) & 255;
            g += (entering >>> 8) & 255;
            b += entering & 255;
            dst[destination++] = packBox(a, r, g, b, scale);
        }
        if (size >= kernel) {
            for (int i = rampUpEnd; i < midEnd; i++) {
                int entering = src[source + i];
                int leaving = src[source + i - kernel];
                a += (entering >>> 24) - (leaving >>> 24);
                r += ((entering >>> 16) & 255) - ((leaving >>> 16) & 255);
                g += ((entering >>> 8) & 255) - ((leaving >>> 8) & 255);
                b += (entering & 255) - (leaving & 255);
                dst[destination++] = packBox(a, r, g, b, scale);
            }
        } else {
            int steady = packBox(a, r, g, b, scale);
            Arrays.fill(dst, destination, destination + (midEnd - rampUpEnd), steady);
            destination += midEnd - rampUpEnd;
        }
        for (int i = midEnd; i < total; i++) {
            int leaving = src[source + i - kernel];
            a -= leaving >>> 24;
            r -= (leaving >>> 16) & 255;
            g -= (leaving >>> 8) & 255;
            b -= leaving & 255;
            dst[destination++] = packBox(a, r, g, b, scale);
        }
    }

    private void boxVerticalShadow(int x0, int x1) {
        int w = x1 - x0;
        int[] acc = BOX_SCRATCH.get();
        Arrays.fill(acc, 0, w, 0);
        int fullAlpha = kernel * 255;
        int total = srcHeight + kernel - 1;
        int rampUpEnd = Math.min(kernel, srcHeight);
        int midEnd = Math.max(kernel, srcHeight);
        for (int y = 0; y < rampUpEnd; y++) {
            int srcRow = y * srcStride + x0;
            int dstRow = y * dstStride + x0;
            for (int dx = 0; dx < w; dx++) {
                int a = acc[dx] + (src[srcRow + dx] >>> 24);
                acc[dx] = a;
                dst[dstRow + dx] = shadowColor(a, fullAlpha);
            }
        }
        if (srcHeight >= kernel) {
            for (int y = rampUpEnd; y < midEnd; y++) {
                int enterRow = y * srcStride + x0;
                int leaveRow = (y - kernel) * srcStride + x0;
                int dstRow = y * dstStride + x0;
                for (int dx = 0; dx < w; dx++) {
                    int a = acc[dx] + (src[enterRow + dx] >>> 24) - (src[leaveRow + dx] >>> 24);
                    acc[dx] = a;
                    dst[dstRow + dx] = shadowColor(a, fullAlpha);
                }
            }
        } else {
            for (int y = rampUpEnd; y < midEnd; y++) {
                int dstRow = y * dstStride + x0;
                for (int dx = 0; dx < w; dx++) {
                    dst[dstRow + dx] = shadowColor(acc[dx], fullAlpha);
                }
            }
        }
        for (int y = midEnd; y < total; y++) {
            int leaveRow = (y - kernel) * srcStride + x0;
            int dstRow = y * dstStride + x0;
            for (int dx = 0; dx < w; dx++) {
                int a = acc[dx] - (src[leaveRow + dx] >>> 24);
                acc[dx] = a;
                dst[dstRow + dx] = shadowColor(a, fullAlpha);
            }
        }
    }

    private void boxVerticalBlur(int x0, int x1, int scale) {
        int w = x1 - x0;
        int[] acc = BOX_SCRATCH.get();
        Arrays.fill(acc, 0, w * 4, 0);
        int total = srcHeight + kernel - 1;
        int rampUpEnd = Math.min(kernel, srcHeight);
        int midEnd = Math.max(kernel, srcHeight);
        for (int y = 0; y < rampUpEnd; y++) {
            int srcRow = y * srcStride + x0;
            int dstRow = y * dstStride + x0;
            for (int dx = 0; dx < w; dx++) {
                int entering = src[srcRow + dx];
                int base = dx * 4;
                int a = acc[base] + (entering >>> 24);
                int r = acc[base + 1] + ((entering >>> 16) & 255);
                int g = acc[base + 2] + ((entering >>> 8) & 255);
                int b = acc[base + 3] + (entering & 255);
                acc[base] = a;
                acc[base + 1] = r;
                acc[base + 2] = g;
                acc[base + 3] = b;
                dst[dstRow + dx] = packBox(a, r, g, b, scale);
            }
        }
        if (srcHeight >= kernel) {
            for (int y = rampUpEnd; y < midEnd; y++) {
                int enterRow = y * srcStride + x0;
                int leaveRow = (y - kernel) * srcStride + x0;
                int dstRow = y * dstStride + x0;
                for (int dx = 0; dx < w; dx++) {
                    int entering = src[enterRow + dx];
                    int leaving = src[leaveRow + dx];
                    int base = dx * 4;
                    int a = acc[base] + (entering >>> 24) - (leaving >>> 24);
                    int r = acc[base + 1] + ((entering >>> 16) & 255) - ((leaving >>> 16) & 255);
                    int g = acc[base + 2] + ((entering >>> 8) & 255) - ((leaving >>> 8) & 255);
                    int b = acc[base + 3] + (entering & 255) - (leaving & 255);
                    acc[base] = a;
                    acc[base + 1] = r;
                    acc[base + 2] = g;
                    acc[base + 3] = b;
                    dst[dstRow + dx] = packBox(a, r, g, b, scale);
                }
            }
        } else {
            for (int y = rampUpEnd; y < midEnd; y++) {
                int dstRow = y * dstStride + x0;
                for (int dx = 0; dx < w; dx++) {
                    int base = dx * 4;
                    dst[dstRow + dx] = packBox(acc[base], acc[base + 1], acc[base + 2], acc[base + 3], scale);
                }
            }
        }
        for (int y = midEnd; y < total; y++) {
            int leaveRow = (y - kernel) * srcStride + x0;
            int dstRow = y * dstStride + x0;
            for (int dx = 0; dx < w; dx++) {
                int leaving = src[leaveRow + dx];
                int base = dx * 4;
                int a = acc[base] - (leaving >>> 24);
                int r = acc[base + 1] - ((leaving >>> 16) & 255);
                int g = acc[base + 2] - ((leaving >>> 8) & 255);
                int b = acc[base + 3] - (leaving & 255);
                acc[base] = a;
                acc[base + 1] = r;
                acc[base + 2] = g;
                acc[base + 3] = b;
                dst[dstRow + dx] = packBox(a, r, g, b, scale);
            }
        }
    }

    private int shadowColor(int a, int fullAlpha) {
        return a < kernel ? 0
                : a == fullAlpha ? shadowPixel
                        : ((a * alphaScale >>> 23) << 24) | ((a * redScale >>> 23) << 16)
                                | ((a * greenScale >>> 23) << 8) | (a * blueScale >>> 23);
    }

    private static int packBox(int a, int r, int g, int b, int scale) {
        return ((a * scale >>> 23) << 24) | ((r * scale >>> 23) << 16)
                | ((g * scale >>> 23) << 8) | (b * scale >>> 23);
    }

    private void weightedTile(int minX, int minY, int maxX, int maxY) {
        int radius = kernel / 2;
        if (!horizontal) {
            weightedVerticalTile(minX, minY, maxX, maxY, radius);
            return;
        }
        for (int y = minY; y < maxY; y++) {
            int sy = y + originY;
            int out = y * dstStride + minX;
            if (sy < 0 || sy >= srcHeight) {
                Arrays.fill(dst, out, out + (maxX - minX), 0);
                continue;
            }
            int row = sy * srcStride;
            for (int x = minX; x < maxX; x++) {
                int begin = x + originX - radius;
                int first = Math.max(0, -begin);
                int last = Math.min(kernel, srcWidth - begin);
                int offset = row + begin + first;
                if (shadow) {
                    float a = 0;
                    for (int k = first; k < last; k++, offset++) {
                        a += (src[offset] >>> 24) * weights[k];
                    }
                    dst[out++] = tint(Math.min(a, 255));
                } else {
                    float a = 0, r = 0, g = 0, b = 0;
                    for (int k = first; k < last; k++, offset++) {
                        int pixel = src[offset];
                        float w = weights[k];
                        a += (pixel >>> 24) * w;
                        r += ((pixel >>> 16) & 255) * w;
                        g += ((pixel >>> 8) & 255) * w;
                        b += (pixel & 255) * w;
                    }
                    dst[out++] = (channel(a) << 24) | (channel(r) << 16) | (channel(g) << 8) | channel(b);
                }
            }
        }
    }

    private void weightedVerticalTile(int minX, int minY, int maxX, int maxY, int radius) {
        int validStart = Math.max(minX, -originX);
        int validEnd = Math.min(maxX, srcWidth - originX);
        if (validStart >= validEnd) {
            for (int y = minY; y < maxY; y++) {
                int out = y * dstStride;
                Arrays.fill(dst, out + minX, out + maxX, 0);
            }
            return;
        }
        int w = validEnd - validStart;
        float[] acc = WEIGHT_SCRATCH.get();
        for (int y = minY; y < maxY; y++) {
            int dstRow = y * dstStride;
            if (minX < validStart)
                Arrays.fill(dst, dstRow + minX, dstRow + validStart, 0);
            if (validEnd < maxX)
                Arrays.fill(dst, dstRow + validEnd, dstRow + maxX, 0);
            int begin = y + originY - radius;
            int first = Math.max(0, -begin);
            int last = Math.min(kernel, srcHeight - begin);
            if (shadow) {
                Arrays.fill(acc, 0, w, 0f);
                for (int k = first; k < last; k++) {
                    float wk = weights[k];
                    int srcRow = (begin + k) * srcStride + originX + validStart;
                    for (int dx = 0; dx < w; dx++) {
                        acc[dx] += (src[srcRow + dx] >>> 24) * wk;
                    }
                }
                int out = dstRow + validStart;
                for (int dx = 0; dx < w; dx++) {
                    dst[out + dx] = tint(Math.min(acc[dx], 255));
                }
            } else {
                Arrays.fill(acc, 0, w * 4, 0f);
                for (int k = first; k < last; k++) {
                    float wk = weights[k];
                    int srcRow = (begin + k) * srcStride + originX + validStart;
                    for (int dx = 0; dx < w; dx++) {
                        int pixel = src[srcRow + dx];
                        int base = dx * 4;
                        acc[base] += (pixel >>> 24) * wk;
                        acc[base + 1] += ((pixel >>> 16) & 255) * wk;
                        acc[base + 2] += ((pixel >>> 8) & 255) * wk;
                        acc[base + 3] += (pixel & 255) * wk;
                    }
                }
                int out = dstRow + validStart;
                for (int dx = 0; dx < w; dx++) {
                    int base = dx * 4;
                    dst[out + dx] = (channel(acc[base]) << 24) | (channel(acc[base + 1]) << 16)
                            | (channel(acc[base + 2]) << 8) | channel(acc[base + 3]);
                }
            }
        }
    }

    private int tint(float coverage) {
        return ((int) (alpha * coverage) << 24) | ((int) (red * coverage) << 16)
                | ((int) (green * coverage) << 8) | (int) (blue * coverage);
    }

    private static int channel(float value) {
        return value > 254f + 15f / 16f ? 255 : (int) value;
    }
}
