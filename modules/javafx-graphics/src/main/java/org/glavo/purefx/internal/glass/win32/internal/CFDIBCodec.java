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

package org.glavo.purefx.internal.glass.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.GlassPNG;
import java.nio.ByteBuffer;
import static java.nio.ByteOrder.LITTLE_ENDIAN;

/// Packed Windows clipboard bitmaps without a BITMAPFILEHEADER.
@NotNullByDefault
public final class CFDIBCodec {
    /// Static utility.
    private CFDIBCodec() {}

    /// Returns a bottom-up sRGB DIB with explicit straight alpha.
    public static byte[] encodeDIBV5FromPNG(byte[] png) {
        var pixels = GlassPNG.decode(png);
        int width = pixels.width(), height = pixels.height();
        int stride = Math.multiplyExact(width, 4), size = Math.multiplyExact(stride, height);
        var dib = ByteBuffer.allocate(Math.addExact(124, size)).order(LITTLE_ENDIAN);
        dib.putInt(124).putInt(width).putInt(height).putShort((short) 1).putShort((short) 32)
                .putInt(3).putInt(size);
        dib.position(40).putInt(0xff0000).putInt(0xff00).putInt(0xff).putInt(0xff000000).putInt(0x73524742);
        dib.putInt(108, 4);
        for (int y = 0; y < height; y++) {
            System.arraycopy(pixels.bgra(), y * stride, dib.array(), 124 + (height - 1 - y) * stride, stride);
        }
        return dib.array();
    }

    /// Decodes uncompressed BGR/BGRA. Unsupported masks and truncated rows return null.
    public static byte @Nullable [] decodeDIBToPNG(byte[] bytes) {
        if (bytes.length < 40)
            return null;
        var dib = ByteBuffer.wrap(bytes).order(LITTLE_ENDIAN);
        int header = dib.getInt(), w = dib.getInt(), signedHeight = dib.getInt();
        if (header != 40 && header != 52 && header != 56 && header != 108 && header != 124)
            return null;
        if (header > bytes.length || w <= 0 || signedHeight == 0 || signedHeight == Integer.MIN_VALUE
                || dib.getShort() != 1)
            return null;
        int bits = dib.getShort(), compression = dib.getInt(), h = Math.abs(signedHeight);
        if (bits != 24 && bits != 32 || compression != 0 && (compression != 3 || bits != 32))
            return null;
        int offset = compression == 3 ? Math.max(header, 52) : header;
        if (bytes.length < offset || compression == 3 && (dib.getInt(40) != 0xff0000
                || dib.getInt(44) != 0xff00 || dib.getInt(48) != 0xff))
            return null;
        boolean alpha = compression == 3 && header >= 56 && dib.getInt(52) == 0xff000000;
        long start = offset + 4L * Integer.toUnsignedLong(dib.getInt(32));
        long stride = (w * (bits / 8L) + 3) & ~3L;
        if (start > bytes.length || stride > (bytes.length - start) / h || (long) w * h > Integer.MAX_VALUE / 4)
            return null;
        byte[] out = new byte[w * h * 4];
        boolean anyAlpha = false;
        for (int y = 0, dst = 0; y < h; y++) {
            int src = (int) (start + stride * (signedHeight < 0 ? y : h - 1 - y));
            for (int x = 0; x < w; x++) {
                out[dst++] = bytes[src++];
                out[dst++] = bytes[src++];
                out[dst++] = bytes[src++];
                byte a = bits == 32 ? bytes[src++] : (byte) 255;
                anyAlpha |= a != 0;
                out[dst++] = a;
            }
        }
        if (!alpha && (!anyAlpha || compression == 3)) {
            for (int i = 3; i < out.length; i += 4)
                out[i] = (byte) 255;
        }
        return GlassPNG.encode(w, h, out);
    }
}
