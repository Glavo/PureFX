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

/** Reusable single-pass convolution for a render-thread-owned Decora peer. */
public final class Convolution implements PureRasterWorkers.Task {
    private static final int TILE = 32;
    private static final int PARALLEL_TILES = 64;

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
            int last = Math.min(first + TILE, horizontal ? srcHeight : srcWidth);
            int size = horizontal ? srcWidth : srcHeight;
            int scale = Integer.MAX_VALUE / (kernel * 255);
            for (int line = first; line < last; line++) {
                boxLine(horizontal ? line * srcStride : line, horizontal ? 1 : srcStride,
                        horizontal ? line * dstStride : line, horizontal ? 1 : dstStride, size, scale);
            }
        } else {
            int x = index % columns * TILE;
            int y = index / columns * TILE;
            weightedTile(x, y, Math.min(x + TILE, dstWidth), Math.min(y + TILE, dstHeight));
        }
    }

    private void boxLine(int source, int inputStep, int destination, int outputStep, int size, int scale) {
        int a = 0;
        int r = 0;
        int g = 0;
        int b = 0;
        for (int i = 0; i < size + kernel - 1; i++) {
            int entering = i < size ? src[source + i * inputStep] : 0;
            int leaving = i >= kernel ? src[source + (i - kernel) * inputStep] : 0;
            a += (entering >>> 24) - (leaving >>> 24);
            if (shadow) {
                dst[destination] = a < kernel ? 0
                        : a == kernel * 255 ? shadowPixel
                                : ((a * alphaScale >>> 23) << 24) | ((a * redScale >>> 23) << 16)
                                        | ((a * greenScale >>> 23) << 8) | (a * blueScale >>> 23);
            } else {
                r += ((entering >>> 16) & 255) - ((leaving >>> 16) & 255);
                g += ((entering >>> 8) & 255) - ((leaving >>> 8) & 255);
                b += (entering & 255) - (leaving & 255);
                dst[destination] = ((a * scale >>> 23) << 24) | ((r * scale >>> 23) << 16)
                        | ((g * scale >>> 23) << 8) | (b * scale >>> 23);
            }
            destination += outputStep;
        }
    }

    private void weightedTile(int minX, int minY, int maxX, int maxY) {
        int step = horizontal ? 1 : srcStride;
        int size = horizontal ? srcWidth : srcHeight;
        int radius = kernel / 2;
        for (int y = minY; y < maxY; y++) {
            int sy = y + originY;
            int out = y * dstStride + minX;
            for (int x = minX; x < maxX; x++) {
                int sx = x + originX;
                int line = horizontal ? sy : sx;
                if (line < 0 || line >= (horizontal ? srcHeight : srcWidth)) {
                    dst[out++] = 0;
                    continue;
                }
                int begin = (horizontal ? sx : sy) - radius;
                int first = Math.max(0, -begin);
                int last = Math.min(kernel, size - begin);
                int offset = (horizontal ? sy * srcStride : sx) + (begin + first) * step;
                float a = 0;
                float r = 0;
                float g = 0;
                float b = 0;
                if (shadow) {
                    for (int k = first; k < last; k++, offset += step) {
                        a += (src[offset] >>> 24) * weights[k];
                    }
                    dst[out++] = tint(Math.min(a, 255));
                } else {
                    for (int k = first; k < last; k++, offset += step) {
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

    private int tint(float coverage) {
        return ((int) (alpha * coverage) << 24) | ((int) (red * coverage) << 16)
                | ((int) (green * coverage) << 8) | (int) (blue * coverage);
    }

    private static int channel(float value) {
        return value > 254f + 15f / 16f ? 255 : (int) value;
    }
}
