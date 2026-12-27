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
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// One mmap-backed XRGB8888 slot. The compositor retains its own file reference.
@SuppressWarnings("restricted")
@NotNullByDefault
final class WaylandShmBuffer implements AutoCloseable {
    /// Display owner.
    private final WaylandHost host;
    /// Native buffer handle.
    private final MemorySegment buffer;
    /// Shared file mapping.
    private final MemorySegment mapping;
    /// Physical dimensions.
    final int width, height;
    /// True until the compositor releases the slot.
    boolean busy;
    /// Changes since this particular mapping was last attached.
    IntDamageRegion pending;
    private boolean first = true;
    int captionHeight;

    /// Creates a one-buffer pool and releases the pool after buffer construction.
    WaylandShmBuffer(WaylandHost host, int width, int height, Runnable released) {
        this.host = host;
        this.width = width;
        this.height = height;
        pending = IntDamageRegion.EMPTY;
        int bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        int fd = open(host.libc);
        try {
            if (host.libc.i("ftruncate", fd, (long) bytes) != 0) throw new IllegalStateException("Cannot size shm");
            var address = host.libc.p("mmap", NULL, (long) bytes, 3, 1, fd, 0L);
            if (address.address() == -1) throw new IllegalStateException("Cannot map shm");
            mapping = address.reinterpret(bytes);
            try {
                var pool = host.create(host.global("wl_shm"), 0, "wl_shm_pool", fd, bytes);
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
                host.libc.i("munmap", mapping, mapping.byteSize());
                throw error;
            }
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Falls back to a private, immediately unlinked POSIX shared object.
    private static int open(XdgCall libc) {
        try (var scratch = Arena.ofConfined()) {
            if (libc.find("memfd_create") != null) {
                int fd = libc.i("memfd_create", scratch.allocateFrom("purefx"), 1);
                if (fd >= 0) return fd;
            }
            var name = scratch.allocateFrom("/purefx-" + UUID.randomUUID());
            int fd = libc.i("shm_open", name, XdgCall.shmFlags(System.getProperty("os.name")), 0600);
            if (fd < 0) throw new IllegalStateException("Cannot allocate shm");
            if (libc.i("shm_unlink", name) != 0) {
                libc.i("close", fd);
                throw new IllegalStateException("Cannot unlink shared memory");
            }
            return fd;
        }
    }

    /// Refreshes only the pixels missing from this free slot.
    long attach(MemorySegment surface, MemorySegment pixels, int top, int opacity) {
        if (first) {
            first = false;
            captionHeight = top;
            pending = IntDamageRegion.of(new IntRect(0, 0, width, height - top));
            if (top != 0) paintCaption(top);
        }
        long bytes = XdgSurface.copyPixels(pixels, mapping.asSlice(4L * width * top), width, pending);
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

    private void paintCaption(int top) {
        for (int y = 0; y < top; y++) {
            int dy = y - top / 2;
            for (int x = 0; x < width; x++) {
                int button = (width - x - 1) / top;
                int dx = (width - x - 1) % top - top / 2;
                int r = Math.max(Math.abs(dx), Math.abs(dy));
                boolean ink = r <= top / 5 && switch (button) {
                    case 0 -> Math.abs(Math.abs(dx) - Math.abs(dy)) < Math.max(1, top / 20);
                    case 1 -> r >= top / 6;
                    case 2 -> dy >= 0 && dy <= top / 20;
                    default -> false;
                };
                int color = ink ? 0xfff0f0f0 : button == 0 ? 0xffa02c35 : 0xff333840;
                mapping.setAtIndex(java.lang.foreign.ValueLayout.JAVA_INT, (long) y * width + x, color);
            }
        }
    }

    @Override public void close() {
        host.destroy(buffer, 0);
        host.libc.i("munmap", mapping, mapping.byteSize());
    }
}
