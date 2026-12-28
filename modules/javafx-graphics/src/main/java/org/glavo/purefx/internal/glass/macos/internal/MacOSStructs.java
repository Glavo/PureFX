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

package org.glavo.purefx.internal.glass.macos.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;

/// LP64 AppKit structures passed by value.
@NotNullByDefault
public final class MacOSStructs {
    /// Two CGFloat coordinates.
    public static final StructLayout POINT = MemoryLayout.structLayout(JAVA_DOUBLE, JAVA_DOUBLE);

    /// Two CGFloat dimensions.
    public static final StructLayout SIZE = POINT;

    /// Origin followed by size.
    public static final StructLayout RECT = MemoryLayout.structLayout(POINT, SIZE);

    /// UTF-16 location and length.
    public static final StructLayout RANGE = MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG);

    /// Static layouts only.
    private MacOSStructs() {}

    /// Packs geometry in native byte order.
    public static MemorySegment box(Arena arena, double... values) {
        return arena.allocateFrom(JAVA_DOUBLE, values);
    }

    /// Reads a CGFloat component.
    public static double at(MemorySegment box, int i) {
        return box.getAtIndex(JAVA_DOUBLE, i);
    }
}
