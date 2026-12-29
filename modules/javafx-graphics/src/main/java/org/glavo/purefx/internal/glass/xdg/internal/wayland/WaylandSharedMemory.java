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

import org.glavo.purefx.internal.ffi.UnixABI;
import org.glavo.purefx.internal.glass.xdg.internal.XDGCall;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Map;
import java.util.UUID;

import static java.lang.foreign.MemorySegment.NULL;

/// The compositor takes its own reference to the file when the pool is created.
@NotNullByDefault
public final class WaylandSharedMemory {
    private static final XDGCall LIBC = XDGCall.libc(Map.of(
            "memfd_create", "ipi", "shm_open", "ipii", "shm_unlink", "ip",
            "ftruncate", "iil", "mmap", "ppliiil", "munmap", "ipl", "close", "ii"));

    final int fd;
    final MemorySegment pixels;

    private WaylandSharedMemory(int fd, MemorySegment pixels) {
        this.fd = fd;
        this.pixels = pixels;
    }

    /// Check a one-pixel pool before consuming an inherited Wayland socket.
    public static void probe() {
        if (!LIBC.hasFunctions("ftruncate", "mmap", "munmap", "close"))
            throw new UnsupportedOperationException("Missing Wayland shared memory functions");
        var pool = allocate(4);
        try {
            pool.unmap();
        } finally {
            pool.closeFile();
        }
    }

    static WaylandSharedMemory allocate(int bytes) {
        var memory = UnixABI.current().sharedMemory();
        try (var scratch = Arena.ofConfined()) {
            if (memory.memfdCloexec() != 0 && LIBC.find("memfd_create") != null) {
                int fd = LIBC.i("memfd_create", scratch.allocateFrom("purefx"), memory.memfdCloexec());
                var pool = map(fd, bytes, NULL);
                if (pool != null)
                    return pool;
            }
            if (LIBC.hasFunctions("shm_open", "shm_unlink")) {
                var name = scratch.allocateFrom("/purefx-" + UUID.randomUUID());
                int fd = LIBC.i("shm_open", name, memory.openFlags(), 0600);
                var pool = map(fd, bytes, name);
                if (pool != null)
                    return pool;
            }
            throw new IllegalStateException("Cannot create a Wayland shared memory pool");
        }
    }

    @SuppressWarnings("restricted")
    private static @Nullable WaylandSharedMemory map(int fd, int bytes, MemorySegment name) {
        if (fd < 0)
            return null;
        boolean mapped = false;
        try {
            if (!name.equals(NULL) && LIBC.i("shm_unlink", name) != 0)
                throw new IllegalStateException("Cannot unlink shared memory");
            if (LIBC.i("ftruncate", fd, (long) bytes) != 0)
                return null;
            var memory = UnixABI.current().sharedMemory();
            var address = LIBC.p("mmap", NULL, (long) bytes, memory.readWrite(), memory.mapShared(), fd, 0L);
            if (address.address() == -1)
                return null;
            var pool = new WaylandSharedMemory(fd, address.reinterpret(bytes));
            mapped = true;
            return pool;
        } finally {
            if (!mapped)
                LIBC.i("close", fd);
        }
    }

    void closeFile() {
        LIBC.i("close", fd);
    }

    void unmap() {
        LIBC.i("munmap", pixels, pixels.byteSize());
    }
}
