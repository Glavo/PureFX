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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// One mmap-backed ARGB8888 slot. The compositor retains its own file reference.
@NotNullByDefault
final class WaylandSHMBuffer implements AutoCloseable {
    /// Display owner.
    private final WaylandHost host;

    /// Native buffer handle.
    private final MemorySegment buffer;

    /// Shared file mapping.
    private final WaylandSharedMemory memory;

    /// Physical dimensions.
    final int width, height;

    /// True until the compositor releases the slot.
    boolean busy;

    /// Changes since this particular mapping was last attached.
    IntDamageRegion pending;
    private boolean first = true;
    int captionHeight;

    /// Creates a one-buffer pool and releases the pool after buffer construction.
    WaylandSHMBuffer(WaylandHost host, int width, int height, Runnable released) {
        this.host = host;
        this.width = width;
        this.height = height;
        pending = IntDamageRegion.EMPTY;
        int bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        memory = WaylandSharedMemory.allocate(bytes);
        try {
            var pool = host.create(host.global("wl_shm"), 0, "wl_shm_pool", memory.fd, bytes);
            try {
                buffer = host.create(pool, 0, "wl_buffer", 0, width, height, width * 4, 0);
            } finally {
                host.destroy(pool, 1);
            }
            host.listen(buffer, (op, args) -> {
                busy = false;
                released.run();
            });
        } catch (Throwable error) {
            memory.unmap();
            throw error;
        } finally {
            memory.closeFile();
        }
    }

    /// Adds a square, immutable ARGB8888 image to a toplevel icon.
    void addIconBuffer(MemorySegment icon, TrayIconImage image) {
        byte[] rgba = image.rgba8Pixels();
        int left = (width - image.width()) / 2;
        int top = (height - image.height()) / 2;
        int offset = 0;
        for (int y = 0; y < image.height(); y++) {
            long index = (long) (top + y) * width + left;
            for (int x = 0; x < image.width(); x++, offset += 4) {
                int a = rgba[offset + 3] & 255;
                int r = ((rgba[offset] & 255) * a + 127) / 255;
                int g = ((rgba[offset + 1] & 255) * a + 127) / 255;
                int b = ((rgba[offset + 2] & 255) * a + 127) / 255;
                memory.pixels.setAtIndex(JAVA_INT, index + x, a << 24 | r << 16 | g << 8 | b);
            }
        }
        host.request(icon, 2, buffer, 1);
    }

    /// Refreshes only the pixels missing from this free slot.
    long attach(MemorySegment surface, MemorySegment pixels, int top, int opacity) {
        var mapping = memory.pixels;
        if (first) {
            first = false;
            captionHeight = top;
            pending = IntDamageRegion.of(new IntRect(0, 0, width, height - top));
            if (top != 0)
                WaylandCaption.paint(mapping, width, top);
        }
        long bytes = XDGSurface.copyPixels(pixels, mapping.asSlice(4L * width * top), width, pending);
        if (opacity < 255) {
            var format = java.lang.foreign.ValueLayout.JAVA_BYTE;
            for (var r : pending.rects()) {
                for (int row = r.y(); row < r.bottom(); row++) {
                    long offset = 4L * ((long) (top + row) * width + r.x());
                    long end = offset + 4L * r.width();
                    for (; offset < end; offset++) {
                        int channel = Byte.toUnsignedInt(mapping.get(format, offset));
                        mapping.set(format, offset, (byte) ((channel * opacity + 127) / 255));
                    }
                }
            }
        }
        host.request(surface, 1, buffer, 0, 0);
        busy = true;
        pending = IntDamageRegion.EMPTY;
        return bytes;
    }

    @Override
    public void close() {
        try {
            host.destroy(buffer, 0);
        } finally {
            memory.unmap();
        }
    }
}
