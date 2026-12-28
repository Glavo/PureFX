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

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.spi.capture.*;
import java.lang.foreign.ValueLayout;
import java.util.concurrent.CompletableFuture;

/// X11 ZPixmap capture on an independent worker-owned connection.
@NotNullByDefault
@SuppressWarnings("restricted")
public record XCBScreenCapture(DisplayTopologyCapability topology) implements ScreenCaptureCapability {
    /// Captures the selected root drawable.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureDisplay(long id) {
        for (var d : topology.displays())
            if (d.displayID() == id)
                return captureRegion(d.logicalBounds());
        return CompletableFuture.completedFuture(null);
    }

    /// Clips to the X screen before issuing GetImage.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureRegion(Rect bounds) {
        var d = topology.displays().getFirst();
        var r = d.physical(bounds.intersect(topology.virtualDesktopLogicalBounds()));
        return CompletableFuture.supplyAsync(() -> r.isEmpty() ? null : capture(r, d.scaleFactor()));
    }

    /// Only standard little-endian depth 24/32 visuals with four bytes per pixel are supported.
    private static @Nullable CapturedFrame capture(IntRect r, float scale) {
        try (var api = new XCBAPI()) {
            var reply = api.reply("get_image",
                    api.request("get_image", 2, api.root, r.x(), r.y(), r.width(), r.height(), -1));
            try {
                int depth = XCBAPI.u8(reply, 1);
                long n = (long) r.width() * r.height();
                if (depth != 24 && depth != 32 || Integer.toUnsignedLong(reply.get(ValueLayout.JAVA_INT, 4)) != n)
                    return null;
                var pixels = reply.reinterpret(32 + 4 * n).asSlice(32);
                for (long i = 0; i < n; i++) {
                    long off = i * 4L;
                    pixels.set(ValueLayout.JAVA_INT_UNALIGNED, off,
                            pixels.get(ValueLayout.JAVA_INT_UNALIGNED, off) | 0xFF000000);
                }
                var frame = CapturedFrame.allocate(r.width(), r.height(), true, scale);
                frame.pixels().copyFrom(pixels);
                return frame;
            } finally {
                api.free(reply);
            }
        } catch (IllegalStateException unavailable) {
            return null;
        }
    }
}
