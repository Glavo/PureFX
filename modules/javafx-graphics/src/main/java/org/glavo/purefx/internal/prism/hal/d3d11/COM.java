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

package org.glavo.purefx.internal.prism.hal.d3d11;

import java.lang.foreign.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.lang.foreign.ValueLayout.*;

/// A single owned COM reference. Destruction is idempotent.
final class COM implements AutoCloseable {
    /// Borrowed until close.
    private final MemorySegment pointer;

    /// Prevents duplicate Release calls.
    private final AtomicBoolean closed = new AtomicBoolean();

    COM(MemorySegment pointer) {
        if (pointer.address() == 0)
            throw new IllegalStateException("Missing COM object");
        this.pointer = pointer;
    }

    /// Checks lifetime before every native operation.
    MemorySegment ptr() {
        if (closed.get())
            throw new IllegalStateException("Closed COM object");
        return pointer;
    }

    /// Releases this reference once.
    @Override
    public void close() {
        if (closed.compareAndSet(false, true))
            Call.Release.result(pointer);
    }

    static COM create(Call call, MemorySegment a0) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, output);
            return new COM(output.get(ADDRESS, 0));
        }
    }

    static COM create(Call call, MemorySegment a0, MemorySegment a1) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, output);
            return new COM(output.get(ADDRESS, 0));
        }
    }

    static COM create(Call call, MemorySegment a0, MemorySegment a1, MemorySegment a2) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, output);
            return new COM(output.get(ADDRESS, 0));
        }
    }

    static COM create(Call call, MemorySegment a0, MemorySegment a1, int a2, MemorySegment a3, long a4) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, a3, a4, output);
            return new COM(output.get(ADDRESS, 0));
        }
    }

    static COM create(Call call, MemorySegment a0, MemorySegment a1, long a2, MemorySegment a3) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, a3, output);
            return new COM(output.get(ADDRESS, 0));
        }
    }

    static COM create(Call call, MemorySegment a0, int a1, MemorySegment a2) {
        try (var arena = Arena.ofConfined()) {
            var output = arena.allocate(ADDRESS);
            call.check(a0, a1, a2, output);
            return new COM(output.get(ADDRESS, 0));
        }
    }

    /// Packs consecutive Win32 UINT fields.
    static MemorySegment ints(Arena arena, int... fields) {
        return arena.allocateFrom(JAVA_INT, fields);
    }

    /// Maps a bounded driver-owned row range.
    @SuppressWarnings("restricted")
    static MemorySegment mapped(MemorySegment mapping, long size) {
        return mapping.get(ADDRESS, 0).reinterpret(size);
    }
}
