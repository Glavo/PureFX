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
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.capture.*;
import java.lang.foreign.*;
import java.util.concurrent.CompletableFuture;
import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// GDI snapshots copied out of the selected bitmap before releasing its DC.
@NotNullByDefault
record Win32ScreenCapture(Win32Displays topology) implements ScreenCaptureCapability {
    /// Captures the exact monitor pixel rectangle.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureDisplay(long id) {
        for (var d : topology.displays())
            if (d.displayID() == id)
                return CompletableFuture.supplyAsync(() -> capture(d.physicalBounds(), d.scaleFactor()));
        return CompletableFuture.completedFuture(null);
    }

    /// Includes every intersecting monitor at native resolution.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureRegion(Rect bounds) {
        IntRect region = IntRect.EMPTY;
        for (var d : topology.displays()) {
            var part = bounds.intersect(d.logicalBounds());
            if (!part.isEmpty())
                region = region.union(d.physical(part));
        }
        var area = region;
        float scale = topology.target(bounds).scaleFactor();
        return CompletableFuture.supplyAsync(() -> area.isEmpty() ? null : capture(area, scale));
    }

    /// Captures layered windows and initializes GDI's unused alpha byte.
    @SuppressWarnings("restricted")
    static @Nullable CapturedFrame capture(IntRect r, float scale) {
        int w = r.width(), h = r.height();
        try (var arena = Arena.ofConfined()) {
            var info = arena.allocate(40, 4);
            info.set(JAVA_INT, 0, 40);
            info.set(JAVA_INT, 4, w);
            info.set(JAVA_INT, 8, -h);
            info.set(JAVA_SHORT, 12, (short) 1);
            info.set(JAVA_SHORT, 14, (short) 32);
            var out = arena.allocate(ADDRESS);
            var dc = GetDC.pointer(NULL);
            if (dc.address() == 0)
                return null;
            MemorySegment copy = NULL, bitmap = NULL, old = NULL;
            try {
                copy = CreateCompatibleDC.handle(dc);
                bitmap = CreateDIBSection.handle(dc, info, 0, out, NULL, 0);
                old = SelectObject.handle(copy, bitmap);
                if (BitBlt.number(copy, 0, 0, w, h, dc, r.x(), r.y(), 0x40cc0020) == 0
                        && BitBlt.number(copy, 0, 0, w, h, dc, r.x(), r.y(), 0x00cc0020) == 0)
                    return null;
                GdiFlush.check();
                var pixels = out.get(ADDRESS, 0).reinterpret(4L * w * h);
                long pixelCount = (long) w * h;
                for (long i = 0; i < pixelCount; i++) {
                    long off = i * 4L;
                    pixels.set(JAVA_INT_UNALIGNED, off, pixels.get(JAVA_INT_UNALIGNED, off) | 0xFF000000);
                }
                var frame = CapturedFrame.allocate(w, h, true, scale);
                frame.pixels().copyFrom(pixels);
                return frame;
            } finally {
                if (old.address() != 0)
                    SelectObject.pointer(copy, old);
                if (bitmap.address() != 0)
                    DeleteObject.number(bitmap);
                if (copy.address() != 0)
                    DeleteDC.number(copy);
                ReleaseDC.number(NULL, dc);
            }
        }
    }
}
