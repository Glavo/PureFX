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

package org.glavo.purefx.internal.glass.spi.capture;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;

/// Top-down, straight-alpha sRGB pixels. Borrowed memory expires on close.
@NotNullByDefault
public interface CapturedFrame extends AutoCloseable {
    /// Borrowed pixel storage.
    MemorySegment pixels();

    /// Physical width.
    int width();

    /// Physical height.
    int height();

    /// Row pitch in bytes.
    int strideBytes();

    /// True for BGRA8, false for RGBA8.
    boolean bgraOrder();

    /// Physical pixels per logical unit.
    float scaleFactor();

    /// Releases storage.
    @Override
    void close();

    /// Allocates tightly packed storage transferable between threads.
    static CapturedFrame allocate(int width, int height, boolean bgraOrder, float scaleFactor) {
        if (width < 1 || height < 1 || !Float.isFinite(scaleFactor) || scaleFactor <= 0)
            throw new IllegalArgumentException("Invalid capture dimensions");
        int stride = Math.multiplyExact(width, 4);
        var arena = Arena.ofShared();
        try {
            return new Snapshot(arena, arena.allocate((long) stride * height, 4), width, height, stride, bgraOrder,
                    scaleFactor);
        } catch (Throwable failure) {
            arena.close();
            throw failure;
        }
    }
}

/// Shared arena owned by a single capture.
@NotNullByDefault
record Snapshot(Arena arena, MemorySegment pixels, int width, int height, int strideBytes,
        boolean bgraOrder, float scaleFactor) implements CapturedFrame {
    /// Allows repeated closure.
    @Override
    public synchronized void close() {
        if (arena.scope().isAlive())
            arena.close();
    }
}
