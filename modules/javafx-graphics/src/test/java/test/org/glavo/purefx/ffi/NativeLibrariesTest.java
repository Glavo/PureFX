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

package test.org.glavo.purefx.ffi;

import org.glavo.purefx.internal.ffi.NativeLibraries;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NativeLibrariesTest {
    @Test
    void reportsEveryMissingCandidateInOrder() {
        var names = List.of("libpurefx-missing.so.1", "libpurefx-missing.so");
        try (Arena arena = Arena.ofConfined()) {
            var error = assertThrows(IllegalArgumentException.class, () -> NativeLibraries.load(arena, names));
            assertTrue(error.getMessage().contains(names.toString()));
            assertEquals(names.size(), error.getSuppressed().length);
        }
    }
}
