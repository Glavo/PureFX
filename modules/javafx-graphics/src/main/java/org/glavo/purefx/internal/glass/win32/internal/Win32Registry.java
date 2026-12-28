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

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Read-only registry key using the original wide-character query API.
@NotNullByDefault
final class Win32Registry implements AutoCloseable {
    /// Key with KEY_QUERY_VALUE access.
    final MemorySegment handle;

    /// Owns an open registry key.
    private Win32Registry(MemorySegment handle) {
        this.handle = handle;
    }

    /// Returns null for missing or inaccessible keys.
    static @Nullable Win32Registry open(int root, String path, Arena arena) {
        var out = arena.allocate(ADDRESS);
        if (RegOpenKeyExW.number(MemorySegment.ofAddress(root), arena.allocateFrom(path, UTF_16LE),
                0, 1, out) != 0)
            return null;
        return new Win32Registry(out.get(ADDRESS, 0));
    }

    /// Reads a DWORD only if both the type and size match.
    int number(String name, int fallback, Arena arena) {
        var value = arena.allocate(JAVA_INT);
        var type = arena.allocate(JAVA_INT);
        var bytes = arena.allocateFrom(JAVA_INT, 4);
        return RegQueryValueExW.number(handle, arena.allocateFrom(name, UTF_16LE), NULL, type, value, bytes) == 0
                && type.get(JAVA_INT, 0) == 4 && bytes.get(JAVA_INT, 0) == 4 ? value.get(JAVA_INT, 0) : fallback;
    }

    /// Releases the key.
    @Override
    public void close() {
        RegCloseKey.number(handle);
    }
}
