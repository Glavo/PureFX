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

package test.org.glavo.purefx.glass.xdg;

import org.glavo.purefx.internal.glass.base.geometry.IntDamageRegion;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.xdg.internal.XDGSurface;
import org.glavo.purefx.internal.glass.xdg.internal.xcb.XCBPixelFormat;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

final class XCBPixelFormatTest {
    private static XCBPixelFormat format(int order, int bits, int unit, int bpp) {
        byte[] data = new byte[56];
        data[29] = 2;
        data[30] = (byte) order;
        data[31] = (byte) bits;
        data[32] = (byte) unit;
        data[33] = 32;
        data[40] = 24;
        data[41] = (byte) bpp;
        data[48] = 32;
        data[49] = 32;
        return new XCBPixelFormat(MemorySegment.ofArray(data), 40);
    }

    @Test
    void usesBitsPerPixelForEachDepth() {
        var format = format(0, 0, 32, 24);
        assertFalse(format.supports(24));
        assertTrue(format.supports(32));
        assertFalse(format.supports(16));
        assertThrows(IllegalStateException.class, () -> format(2, 0, 32, 32));
    }

    @Test
    void packsStripesAndSharedDamageInServerOrderAndCapturesOpaqueBGRA() {
        byte[] source = { 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16 };
        var pixels = MemorySegment.ofArray(source);
        var damage = IntDamageRegion.of(new IntRect(1, 0, 1, 2));
        for (int order : new int[] { 0, 1 }) {
            var format = format(order, 0, 32, 32);
            assertTrue(format.supports(24));
            assertEquals(order == 0, format.acceptsBGRA());
            byte[] expected = order == 0 ? source
                    : new byte[] { 4, 3, 2, 1, 8, 7, 6, 5, 12, 11, 10, 9, 16, 15, 14, 13 };
            byte[] stripe = new byte[9];
            format.pack(pixels, 4, MemorySegment.ofArray(stripe), 1, 2);
            assertArrayEquals(Arrays.copyOfRange(expected, 4, 12), Arrays.copyOfRange(stripe, 1, 9));

            byte[] shared = new byte[16];
            var dst = MemorySegment.ofArray(shared);
            assertEquals(8, XDGSurface.copyPixels(pixels, dst, 2, damage, format.order()));
            assertArrayEquals(new byte[] { 0, 0, 0, 0, expected[4], expected[5], expected[6], expected[7],
                    0, 0, 0, 0, expected[12], expected[13], expected[14], expected[15] }, shared);
            var full = IntDamageRegion.of(new IntRect(0, 0, 2, 2));
            assertEquals(16, XDGSurface.copyPixels(pixels, dst, 2, full, format.order()));
            assertArrayEquals(expected, shared);
            byte[] captured = new byte[16];
            format.capture(dst, MemorySegment.ofArray(captured), 4);
            assertArrayEquals(new byte[] { 1, 2, 3, -1, 5, 6, 7, -1, 9, 10, 11, -1, 13, 14, 15, -1 }, captured);
        }
    }

    @Test
    void bitmapBitAndByteOrdersAreIndependent() {
        var msb = format(1, 1, 32, 32);
        assertTrue(msb.supportsBitmap());
        assertEquals(4, msb.bitmapByte(32));
        assertEquals(128, msb.bitmapBit(32));
        var mixed = format(1, 0, 32, 32);
        assertEquals(7, mixed.bitmapByte(32));
        assertEquals(1, mixed.bitmapBit(32));
        assertEquals(2, format(0, 1, 16, 32).bitmapByte(31));
        assertFalse(format(0, 0, 64, 32).supportsBitmap());
    }
}
