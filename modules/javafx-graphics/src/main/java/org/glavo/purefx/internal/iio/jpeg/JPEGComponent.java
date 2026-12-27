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

package org.glavo.purefx.internal.iio.jpeg;

import java.io.IOException;
import java.util.Arrays;

/** A padded component plane. Only progressive scans retain coefficients across scans. */
final class JPEGComponent {
    static final int[] ZIGZAG = {
             0,  1,  8, 16,  9,  2,  3, 10,
            17, 24, 32, 25, 18, 11,  4,  5,
            12, 19, 26, 33, 40, 48, 41, 34,
            27, 20, 13,  6,  7, 14, 21, 28,
            35, 42, 49, 56, 57, 50, 43, 36,
            29, 22, 15, 23, 30, 37, 44, 51,
            58, 59, 52, 45, 38, 31, 39, 46,
            53, 60, 61, 54, 47, 55, 62, 63
    };

    private static final double[] BASIS = new double[64];

    static {
        for (int x = 0; x < 8; x++) {
            BASIS[x * 8] = Math.sqrt(0.125);
            for (int u = 1; u < 8; u++) {
                BASIS[x * 8 + u] = 0.5 * Math.cos((2 * x + 1) * u * Math.PI / 16);
            }
        }
    }

    final int id;
    final int horizontal;
    final int vertical;
    final int tableIndex;
    final int[] precision = new int[64];
    int width;
    int height;
    int stride;
    int rows;
    int[] quantization;
    short[] coefficients;
    private byte[] samples;
    private final double[] scratch = new double[64];

    JPEGComponent(int id, int sampling, int tableIndex) throws IOException {
        this.id = id;
        this.horizontal = sampling >>> 4;
        this.vertical = sampling & 15;
        this.tableIndex = tableIndex;
        if (horizontal < 1 || horizontal > 4 || vertical < 1 || vertical > 4 || tableIndex > 3) {
            throw new IOException("Invalid JPEG sampling factors or quantization table index");
        }
        Arrays.fill(precision, -1);
    }

    void allocate(boolean progressive) {
        samples = new byte[stride * rows];
        if (progressive) {
            coefficients = new short[samples.length];
        }
    }

    void finish() throws IOException {
        if (precision[0] < 0) {
            throw new IOException("Missing JPEG component scan");
        }
        if (coefficients != null) {
            for (int y = 0; y * 8 < height; y++) {
                for (int x = 0; x * 8 < width; x++) {
                    inverseTransform(coefficients, y * 8 * stride + x * 64, x, y);
                }
            }
            coefficients = null;
        }
    }

    void inverseTransform(short[] block, int offset, int blockX, int blockY) {
        int destination = blockY * 8 * stride + blockX * 8;
        int last = 63;
        while (last > 0 && block[offset + last] == 0) {
            last--;
        }
        if (last == 0) {
            byte value = (byte) clamp(128 + ((block[offset] * quantization[0] + 4) >> 3));
            for (int y = 0; y < 8; y++, destination += stride) {
                Arrays.fill(samples, destination, destination + 8, value);
            }
            return;
        }

        int frequencies = (last >> 3) + 1;
        for (int v = 0; v < frequencies; v++) {
            int row = v * 8;
            for (int x = 0; x < 8; x++) {
                double sum = 0;
                for (int u = 0; u < 8; u++) {
                    sum += BASIS[x * 8 + u] * block[offset + row + u] * quantization[row + u];
                }
                scratch[row + x] = sum;
            }
        }
        for (int y = 0; y < 8; y++, destination += stride) {
            for (int x = 0; x < 8; x++) {
                double sum = 0;
                for (int v = 0; v < frequencies; v++) {
                    sum += BASIS[y * 8 + v] * scratch[v * 8 + x];
                }
                samples[destination + x] = (byte) clamp(128 + (int) Math.floor(sum + 0.5));
            }
        }
    }

    static int clamp(int value) {
        return Math.clamp(value, 0, 255);
    }

    int sample(int x, int y, int maxH, int maxV) {
        if (horizontal == maxH && vertical == maxV) {
            return samples[y * stride + x] & 255;
        }
        // Match libjpeg's box expansion for 4:1:1 and very narrow chroma planes.
        if (maxH == 4 * horizontal || (maxH == 2 * horizontal && width <= 2)) {
            return samples[(y * vertical / maxV) * stride + x * horizontal / maxH] & 255;
        }
        // JPEG samples are centered in their subsampling cells. Extend edges, not MCU padding.
        int dx = 2 * maxH;
        int dy = 2 * maxV;
        int sx = Math.max(0, (2 * x + 1) * horizontal - maxH);
        int sy = Math.max(0, (2 * y + 1) * vertical - maxV);
        int left = sx / dx;
        int top = sy / dy;
        int right = Math.min(left + 1, width - 1);
        int bottom = Math.min(top + 1, height - 1);
        int wx = sx % dx;
        int wy = sy % dy;
        int a = (samples[top * stride + left] & 255) * (dx - wx) + (samples[top * stride + right] & 255) * wx;
        int b = (samples[bottom * stride + left] & 255) * (dx - wx) + (samples[bottom * stride + right] & 255) * wx;
        // Alternate the direction of half-way rounding to avoid a chroma bias.
        int rounding = dx * dy / 2;
        if (vertical == maxV) {
            rounding -= 1 - (x & 1);
        } else if (horizontal == maxH) {
            rounding -= 1 - (y & 1);
        } else {
            rounding -= x & 1;
        }
        return (a * (dy - wy) + b * wy + rounding) / (dx * dy);
    }
}
