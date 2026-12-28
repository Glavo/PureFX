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

package org.glavo.purefx.internal.prism.hal.vulkan;

import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;

/// Aligned, zero-initialized native records for the 64-bit Vulkan ABI.
final class VkUtil {
    /// No instances.
    private VkUtil() {}

    /// Allocates a tagged structure with a null extension chain.
    static MemorySegment struct(Arena arena, int size, int tag) {
        var data = arena.allocate(size, 8);
        i(data, 0, tag);
        return data;
    }

    /// Writes a native 32-bit field.
    static void i(MemorySegment data, int offset, int value) {
        data.set(JAVA_INT, offset, value);
    }

    /// Writes a native 64-bit field.
    static void put(MemorySegment data, int offset, long value) {
        data.set(JAVA_LONG, offset, value);
    }

    /// Writes an address field.
    static void ptr(MemorySegment data, int offset, MemorySegment value) {
        data.set(ADDRESS, offset, value);
    }

    /// Writes a single precision field.
    static void f(MemorySegment data, int offset, float value) {
        data.set(JAVA_FLOAT, offset, value);
    }
}
