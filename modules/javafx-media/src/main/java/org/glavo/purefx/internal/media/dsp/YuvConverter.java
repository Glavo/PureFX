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

package org.glavo.purefx.internal.media.dsp;

import java.nio.ByteBuffer;

/// Fast pure-Java BT.601 / BT.709 NV12 and I420 to BGRA_PRE converter with opaque alpha (0xFF).
public final class YuvConverter {
    private YuvConverter() {}

    public static void nv12ToBgra(ByteBuffer nv12, int yStride, int uvOffset, int uvStride,
                                  int width, int height, ByteBuffer bgraOut, boolean bt709) {
        int dstStride = width * 4;
        for (int y = 0; y < height; y++) {
            int yRow = y * yStride;
            int uvRow = uvOffset + (y >> 1) * uvStride;
            int outRow = y * dstStride;
            for (int x = 0; x < width; x++) {
                int luma = nv12.get(yRow + x) & 0xff;
                int uvIdx = uvRow + (x & ~1);
                int cb = nv12.get(uvIdx) & 0xff;
                int cr = nv12.get(uvIdx + 1) & 0xff;
                writeBgra(bgraOut, outRow + x * 4, luma, cb, cr, bt709);
            }
        }
    }

    public static void i420ToBgra(ByteBuffer yPlane, int yStride, ByteBuffer uPlane, int uStride,
                                  ByteBuffer vPlane, int vStride, int width, int height,
                                  ByteBuffer bgraOut, boolean bt709) {
        int dstStride = width * 4;
        for (int y = 0; y < height; y++) {
            int yRow = y * yStride;
            int uRow = (y >> 1) * uStride;
            int vRow = (y >> 1) * vStride;
            int outRow = y * dstStride;
            for (int x = 0; x < width; x++) {
                int luma = yPlane.get(yRow + x) & 0xff;
                int cx = x >> 1;
                int cb = uPlane.get(uRow + cx) & 0xff;
                int cr = vPlane.get(vRow + cx) & 0xff;
                writeBgra(bgraOut, outRow + x * 4, luma, cb, cr, bt709);
            }
        }
    }

    private static void writeBgra(ByteBuffer dst, int offset, int y, int u, int v, boolean bt709) {
        int c = Math.max(0, y - 16);
        int d = u - 128;
        int e = v - 128;
        int r, g, b;
        if (bt709) {
            r = (298 * c + 459 * e + 128) >> 8;
            g = (298 * c - 55 * d - 136 * e + 128) >> 8;
            b = (298 * c + 541 * d + 128) >> 8;
        } else {
            r = (298 * c + 409 * e + 128) >> 8;
            g = (298 * c - 100 * d - 208 * e + 128) >> 8;
            b = (298 * c + 516 * d + 128) >> 8;
        }
        dst.put(offset, (byte) Math.clamp(b, 0, 255));
        dst.put(offset + 1, (byte) Math.clamp(g, 0, 255));
        dst.put(offset + 2, (byte) Math.clamp(r, 0, 255));
        dst.put(offset + 3, (byte) 0xFF);
    }
}
