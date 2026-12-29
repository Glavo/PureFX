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
import org.glavo.purefx.internal.interop.UnixLibraryNames;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NativeLibrariesTest {
    @Test
    void aixLooksForMatchingArchiveMembersBeforeGenericOnes() {
        var names = List.of("libxcb.so.1", "libxcb.so");
        assertEquals(List.of("libxcb.so.1", "libxcb.a(libxcb.so.1)", "libxcb.so", "libxcb.a(libxcb.so)",
                "libxcb.a(shr_64.o)", "libxcb.a(shr64.o)", "libxcb.a(shr.o)"),
                UnixLibraryNames.candidates("AIX", names));
        assertEquals(names, UnixLibraryNames.candidates("GNU", names));
        var explicit = List.of("/opt/libfoo.so", "libfoo.a(shr.o)", "libfoo.software");
        assertEquals(explicit, UnixLibraryNames.candidates("AIX", explicit));
        assertEquals(List.of("libavcodec.so.61", "libavcodec.a(libavcodec.so.61)"),
                UnixLibraryNames.candidates("AIX", List.of("libavcodec.so.61")));
    }

    @Test
    void reportsEveryMissingCandidateInOrder() {
        var names = List.of("libpurefx-missing.so.1", "libpurefx-missing.so");
        try (Arena arena = Arena.ofConfined()) {
            var error = assertThrows(IllegalArgumentException.class, () -> NativeLibraries.load(arena, names));
            var candidates = UnixLibraryNames.candidates(names);
            assertTrue(error.getMessage().contains(candidates.toString()));
            assertEquals(candidates.size(), error.getSuppressed().length);
        }
    }
}
