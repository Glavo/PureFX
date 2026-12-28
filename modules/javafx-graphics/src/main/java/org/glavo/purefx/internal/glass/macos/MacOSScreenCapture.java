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

package org.glavo.purefx.internal.glass.macos;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.capture.*;
import java.lang.foreign.*;
import java.util.concurrent.CompletableFuture;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.box;

/// CoreGraphics capture uses top-left global points, unlike AppKit.
@NotNullByDefault
record MacOSScreenCapture(MacOSDisplays topology) implements ScreenCaptureCapability {
    /// Reads the full backing resolution.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureDisplay(long id) {
        for (var d : topology.displays())
            if (d.displayID() == id)
                return CompletableFuture.supplyAsync(() -> capture((int) id, d.logicalBounds()));
        return CompletableFuture.completedFuture(null);
    }

    /// Requests an on-screen composite without window shadows.
    @Override
    public CompletableFuture<@Nullable CapturedFrame> captureRegion(Rect area) {
        var r = area.intersect(topology.virtualDesktopLogicalBounds());
        return CompletableFuture.supplyAsync(() -> r.isEmpty() ? null : capture(0, r));
    }

    /// Converts a retained CGImage to opaque BGRA.
    private static @Nullable CapturedFrame capture(int id, Rect r) {
        String function = id == 0 ? "CGWindowListCreateImage" : "CGDisplayCreateImage";
        if (!available(function) || available("CGPreflightScreenCaptureAccess")
                && (byte) call("CGPreflightScreenCaptureAccess") == 0)
            return null;
        try (var a = Arena.ofConfined()) {
            var image = (MemorySegment) (id == 0 ? call(function, box(a, r.x(), r.y(), r.width(), r.height()), 1, 0, 0)
                    : call(function, id));
            if (image.address() == 0)
                return null;
            MemorySegment space = MemorySegment.NULL, context = MemorySegment.NULL;
            try {
                int w = Math.toIntExact((long) call("CGImageGetWidth", image));
                int h = Math.toIntExact((long) call("CGImageGetHeight", image));
                space = (MemorySegment) call("CGColorSpaceCreateDeviceRGB");
                if (space.address() == 0 || w == 0 || h == 0)
                    return null;
                var frame = CapturedFrame.allocate(w, h, true, w / r.width());
                try {
                    context = (MemorySegment) call("CGBitmapContextCreate", frame.pixels(), (long) w, (long) h,
                            8L, 4L * w, space, 0x2002);
                    if (context.address() == 0) {
                        frame.close();
                        return null;
                    }
                    call("CGContextDrawImage", context, box(a, 0, 0, w, h), image);
                    for (long i = 3; i < frame.pixels().byteSize(); i += 4)
                        frame.pixels().set(ValueLayout.JAVA_BYTE, i, (byte) 255);
                    return frame;
                } catch (Throwable error) {
                    frame.close();
                    throw error;
                }
            } finally {
                if (context.address() != 0)
                    call("CGContextRelease", context);
                if (space.address() != 0)
                    call("CGColorSpaceRelease", space);
                call("CGImageRelease", image);
            }
        }
    }
}
