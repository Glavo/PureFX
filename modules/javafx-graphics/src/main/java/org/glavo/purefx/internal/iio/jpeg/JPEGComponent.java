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
        0, 1, 8, 16, 9, 2, 3, 10,
        17, 24, 32, 25, 18, 11, 4, 5,
        12, 19, 26, 33, 40, 48, 41, 34,
        27, 20, 13, 6, 7, 14, 21, 28,
        35, 42, 49, 56, 57, 50, 43, 36,
        29, 22, 15, 23, 30, 37, 44, 51,
        58, 59, 52, 45, 38, 31, 39, 46,
        53, 60, 61, 54, 47, 55, 62, 63
    };

    private static final int CONST_BITS = 13;
    private static final int PASS1_BITS = 2;
    private static final int FIX_0_298631336 = 2446;
    private static final int FIX_0_390180644 = 3196;
    private static final int FIX_0_541196100 = 4433;
    private static final int FIX_0_765366865 = 6270;
    private static final int FIX_0_899976223 = 7373;
    private static final int FIX_1_175875602 = 9633;
    private static final int FIX_1_501321110 = 12299;
    private static final int FIX_1_847759065 = 15137;
    private static final int FIX_1_961570560 = 16069;
    private static final int FIX_2_053119869 = 16819;
    private static final int FIX_2_562915447 = 20995;
    private static final int FIX_3_072711026 = 25172;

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
    byte[] samples;
    private final int[] workspace = new int[64];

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
        int[] q = quantization;
        if (last == 0) {
            byte value = (byte) clamp(128 + ((block[offset] * q[0] + 4) >> 3));
            for (int y = 0; y < 8; y++, destination += stride) {
                Arrays.fill(samples, destination, destination + 8, value);
            }
            return;
        }

        // Separable integer IDCT (IJG jpeg_idct_islow / Loeffler-AAN butterfly).
        int[] ws = workspace;
        for (int col = 0; col < 8; col++) {
            int i0 = offset + col;
            if (block[i0 + 8] == 0 && block[i0 + 16] == 0 && block[i0 + 24] == 0
                    && block[i0 + 32] == 0 && block[i0 + 40] == 0
                    && block[i0 + 48] == 0 && block[i0 + 56] == 0) {
                int dc = (block[i0] * q[col]) << PASS1_BITS;
                ws[col] = dc;
                ws[col + 8] = dc;
                ws[col + 16] = dc;
                ws[col + 24] = dc;
                ws[col + 32] = dc;
                ws[col + 40] = dc;
                ws[col + 48] = dc;
                ws[col + 56] = dc;
                continue;
            }
            int z2 = block[i0 + 16] * q[col + 16];
            int z3 = block[i0 + 48] * q[col + 48];
            int z1 = (z2 + z3) * FIX_0_541196100;
            int tmp2 = z1 + z3 * (-FIX_1_847759065);
            int tmp3 = z1 + z2 * FIX_0_765366865;
            z2 = block[i0] * q[col];
            z3 = block[i0 + 32] * q[col + 32];
            int tmp0 = (z2 + z3) << CONST_BITS;
            int tmp1 = (z2 - z3) << CONST_BITS;
            int tmp10 = tmp0 + tmp3;
            int tmp13 = tmp0 - tmp3;
            int tmp11 = tmp1 + tmp2;
            int tmp12 = tmp1 - tmp2;

            tmp0 = block[i0 + 56] * q[col + 56];
            tmp1 = block[i0 + 40] * q[col + 40];
            tmp2 = block[i0 + 24] * q[col + 24];
            tmp3 = block[i0 + 8] * q[col + 8];
            z1 = tmp0 + tmp3;
            z2 = tmp1 + tmp2;
            z3 = tmp0 + tmp2;
            int z4 = tmp1 + tmp3;
            int z5 = (z3 + z4) * FIX_1_175875602;
            tmp0 *= FIX_0_298631336;
            tmp1 *= FIX_2_053119869;
            tmp2 *= FIX_3_072711026;
            tmp3 *= FIX_1_501321110;
            z1 *= -FIX_0_899976223;
            z2 *= -FIX_2_562915447;
            z3 = z3 * (-FIX_1_961570560) + z5;
            z4 = z4 * (-FIX_0_390180644) + z5;
            tmp0 += z1 + z3;
            tmp1 += z2 + z4;
            tmp2 += z2 + z3;
            tmp3 += z1 + z4;

            int shift = CONST_BITS - PASS1_BITS;
            int round = 1 << (shift - 1);
            ws[col] = (tmp10 + tmp3 + round) >> shift;
            ws[col + 56] = (tmp10 - tmp3 + round) >> shift;
            ws[col + 8] = (tmp11 + tmp2 + round) >> shift;
            ws[col + 48] = (tmp11 - tmp2 + round) >> shift;
            ws[col + 16] = (tmp12 + tmp1 + round) >> shift;
            ws[col + 40] = (tmp12 - tmp1 + round) >> shift;
            ws[col + 24] = (tmp13 + tmp0 + round) >> shift;
            ws[col + 32] = (tmp13 - tmp0 + round) >> shift;
        }

        int finalShift = CONST_BITS + PASS1_BITS + 3;
        int finalRound = 1 << (finalShift - 1);
        byte[] out = samples;
        for (int row = 0; row < 8; row++, destination += stride) {
            int r = row * 8;
            int d0 = ws[r], d1 = ws[r + 1], d2 = ws[r + 2], d3 = ws[r + 3];
            int d4 = ws[r + 4], d5 = ws[r + 5], d6 = ws[r + 6], d7 = ws[r + 7];
            if ((d1 | d2 | d3 | d4 | d5 | d6 | d7) == 0) {
                byte dc = (byte) clamp(128 + ((d0 + (1 << (PASS1_BITS + 2))) >> (PASS1_BITS + 3)));
                Arrays.fill(out, destination, destination + 8, dc);
                continue;
            }
            int z2 = d2;
            int z3 = d6;
            int z1 = (z2 + z3) * FIX_0_541196100;
            int tmp2 = z1 + z3 * (-FIX_1_847759065);
            int tmp3 = z1 + z2 * FIX_0_765366865;
            int tmp0 = (d0 + d4) << CONST_BITS;
            int tmp1 = (d0 - d4) << CONST_BITS;
            int tmp10 = tmp0 + tmp3;
            int tmp13 = tmp0 - tmp3;
            int tmp11 = tmp1 + tmp2;
            int tmp12 = tmp1 - tmp2;

            tmp0 = d7;
            tmp1 = d5;
            tmp2 = d3;
            tmp3 = d1;
            z1 = tmp0 + tmp3;
            z2 = tmp1 + tmp2;
            z3 = tmp0 + tmp2;
            int z4 = tmp1 + tmp3;
            int z5 = (z3 + z4) * FIX_1_175875602;
            tmp0 *= FIX_0_298631336;
            tmp1 *= FIX_2_053119869;
            tmp2 *= FIX_3_072711026;
            tmp3 *= FIX_1_501321110;
            z1 *= -FIX_0_899976223;
            z2 *= -FIX_2_562915447;
            z3 = z3 * (-FIX_1_961570560) + z5;
            z4 = z4 * (-FIX_0_390180644) + z5;
            tmp0 += z1 + z3;
            tmp1 += z2 + z4;
            tmp2 += z2 + z3;
            tmp3 += z1 + z4;

            out[destination] = (byte) clamp(128 + ((tmp10 + tmp3 + finalRound) >> finalShift));
            out[destination + 7] = (byte) clamp(128 + ((tmp10 - tmp3 + finalRound) >> finalShift));
            out[destination + 1] = (byte) clamp(128 + ((tmp11 + tmp2 + finalRound) >> finalShift));
            out[destination + 6] = (byte) clamp(128 + ((tmp11 - tmp2 + finalRound) >> finalShift));
            out[destination + 2] = (byte) clamp(128 + ((tmp12 + tmp1 + finalRound) >> finalShift));
            out[destination + 5] = (byte) clamp(128 + ((tmp12 - tmp1 + finalRound) >> finalShift));
            out[destination + 3] = (byte) clamp(128 + ((tmp13 + tmp0 + finalRound) >> finalShift));
            out[destination + 4] = (byte) clamp(128 + ((tmp13 - tmp0 + finalRound) >> finalShift));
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
