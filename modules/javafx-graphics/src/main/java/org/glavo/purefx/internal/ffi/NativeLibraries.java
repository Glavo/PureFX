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

package org.glavo.purefx.internal.ffi;

import org.glavo.purefx.internal.interop.UnixLibraryNames;

import java.lang.foreign.Arena;
import java.lang.foreign.SymbolLookup;
import java.util.List;

public final class NativeLibraries {
    private NativeLibraries() {}

    /// Tries library names in order using the system loader's search path.
    @SuppressWarnings("restricted")
    public static SymbolLookup load(Arena arena, List<String> names) {
        names = UnixLibraryNames.candidates(names);
        IllegalArgumentException failure = null;
        for (String name : names) {
            try {
                return SymbolLookup.libraryLookup(name, arena);
            } catch (IllegalArgumentException | UnsatisfiedLinkError ex) {
                if (failure == null)
                    failure = new IllegalArgumentException("Cannot load any of " + names);
                failure.addSuppressed(ex);
            }
        }
        if (failure == null)
            throw new IllegalArgumentException("No library names");
        throw failure;
    }
}
