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

package org.glavo.purefx.internal.glass.xdg.internal.xcb;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

import static java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED;
import static org.glavo.purefx.internal.glass.xdg.internal.xcb.XCBAPI.u8;

/// ZPixmap and bitmap orders belong to the server, independently of the client CPU.
public final class XCBPixelFormat {
    static final ValueLayout.OfInt BGRA = JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private final ValueLayout.OfInt pixel;
    private final int byteXor, bitXor;
    private final boolean bitmapSupported;
    private final boolean depth24, depth32;

    public XCBPixelFormat(MemorySegment setup, int formatsOffset) {
        int order = u8(setup, 30);
        int bits = u8(setup, 31);
        int unit = u8(setup, 32);
        if (order > 1)
            throw new IllegalStateException("Invalid X11 image byte order");
        pixel = order == 0 ? BGRA : JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
        bitmapSupported = bits <= 1 && (unit == 8 || unit == 16 || unit == 32) && u8(setup, 33) == 32;
        byteXor = bits == order ? 0 : unit / 8 - 1;
        bitXor = bits == 0 ? 0 : 7;

        boolean rgb = false, argb = false;
        for (int i = 0; i < u8(setup, 29); i++) {
            int offset = formatsOffset + i * 8;
            if (u8(setup, offset + 1) == 32) {
                rgb |= u8(setup, offset) == 24;
                argb |= u8(setup, offset) == 32;
            }
        }
        depth24 = rgb;
        depth32 = argb;
    }

    public boolean supports(int depth) {
        return depth == 24 && depth24 || depth == 32 && depth32;
    }

    public boolean supportsBitmap() {
        return bitmapSupported;
    }

    public int bitmapByte(int x) {
        return (x >>> 3) ^ byteXor;
    }

    public int bitmapBit(int x) {
        return 1 << ((x & 7) ^ bitXor);
    }

    public ByteOrder order() {
        return pixel.order();
    }

    public boolean acceptsBGRA() {
        return pixel.order() == ByteOrder.LITTLE_ENDIAN;
    }

    public void pack(MemorySegment source, long offset, MemorySegment dest, long destOffset, long count) {
        MemorySegment.copy(source, BGRA, offset, dest, pixel, destOffset, count);
    }

    public void capture(MemorySegment source, MemorySegment dest, long count) {
        for (long i = 0; i < count; i++) {
            dest.setAtIndex(BGRA, i, source.getAtIndex(pixel, i) | 0xff000000);
        }
    }
}
