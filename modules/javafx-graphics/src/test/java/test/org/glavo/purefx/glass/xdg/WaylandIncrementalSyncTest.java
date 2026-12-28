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
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Simulates two compositor slots without requiring a Wayland socket.
@NotNullByDefault
final class WaylandIncrementalSyncTest {
    /// Delayed release must catch up with every missed edit while preserving the gap.
    @Test
    void busySlotsRetainIndependentDamage() {
        var pixels = MemorySegment.ofArray(new byte[128 * 64 * 4]);
        var a = MemorySegment.ofArray(new byte[128 * 64 * 4]);
        var b = MemorySegment.ofArray(new byte[128 * 64 * 4]);
        var full = IntDamageRegion.of(new IntRect(0, 0, 128, 64));
        pixels.fill((byte) 1);
        assertEquals(pixels.byteSize(), XDGSurface.copyPixels(pixels, a, 128, full));
        pixels.asSlice(0, 8).fill((byte) 2);
        var pendingA = IntDamageRegion.of(new IntRect(0, 0, 2, 1));
        assertEquals(pixels.byteSize(), XDGSurface.copyPixels(pixels, b, 128, full));
        var pendingB = IntDamageRegion.EMPTY;
        for (int y = 60; y < 64; y++) {
            pixels.asSlice((y * 128 + 124) * 4L, 16).fill((byte) y);
            var damage = IntDamageRegion.of(new IntRect(124, y, 4, 1));
            pendingA = pendingA.unionBounded(damage);
            pendingB = pendingB.unionBounded(damage);
        }
        assertEquals(72, XDGSurface.copyPixels(pixels, a, 128, pendingA));
        assertEquals(64, XDGSurface.copyPixels(pixels, b, 128, pendingB));
        assertEquals(-1, pixels.mismatch(a));
        assertEquals(-1, pixels.mismatch(b));
    }
}
