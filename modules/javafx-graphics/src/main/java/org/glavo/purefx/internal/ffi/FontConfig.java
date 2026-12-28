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

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Optional fontconfig snapshot. No pointers escape the query.
public record FontConfig(List<Path> files, Map<String, String> families) {
    public static FontConfig query(boolean freeBSD) {
        if (FontConfig.class.getModule().isNativeAccessEnabled()) {
            try (Arena arena = Arena.ofConfined()) {
                return new Query(arena, freeBSD).read();
            } catch (VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable unavailable) {
                // Absent, incomplete or inaccessible library. Use directory discovery.
            }
        }
        return new FontConfig(List.of(), Map.of());
    }

    private static final class Query {
        private final Arena arena;
        private final SymbolLookup library;
        private final MethodHandle getString;
        private final MethodHandle destroyPattern;
        private final MemorySegment output;

        Query(Arena arena, boolean freeBSD) {
            this.arena = arena;
            library = SymbolLookup.libraryLookup(freeBSD ? "/usr/local/lib/libfontconfig.so" : "libfontconfig.so.1",
                    arena);
            getString = function("FcPatternGetString",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
            destroyPattern = function("FcPatternDestroy", FunctionDescriptor.ofVoid(ADDRESS));
            output = arena.allocate(ADDRESS);
        }

        private MethodHandle function(String name, FunctionDescriptor descriptor) {
            return Linker.nativeLinker().downcallHandle(library.find(name).orElseThrow(), descriptor);
        }

        private String property(MemorySegment pattern, MemorySegment key) throws Throwable {
            if ((int) getString.invokeExact(pattern, key, 0, output) != 0)
                return null;
            MemorySegment value = output.get(ADDRESS, 0);
            return value.equals(NULL) ? null : value.reinterpret(65536).getString(0);
        }

        FontConfig read() throws Throwable {
            var destroy = function("FcConfigDestroy", FunctionDescriptor.ofVoid(ADDRESS));
            var init = function("FcInitLoadConfigAndFonts", FunctionDescriptor.of(ADDRESS));
            MemorySegment config = (MemorySegment) init.invokeExact();
            if (config.equals(NULL))
                throw new IllegalStateException("Fontconfig initialization failed");
            try {
                var getFonts = function("FcConfigGetFonts", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT));
                MemorySegment set = (MemorySegment) getFonts.invokeExact(config, 0);
                var files = new LinkedHashSet<Path>();
                if (!set.equals(NULL)) {
                    // FcFontSet contains two ints followed by an array pointer.
                    set = set.reinterpret(8 + ADDRESS.byteSize());
                    int count = set.get(JAVA_INT, 0);
                    MemorySegment patterns = set.get(ADDRESS, 8);
                    if (count > 0 && count <= 1_000_000 && !patterns.equals(NULL)) {
                        patterns = patterns.reinterpret(count * ADDRESS.byteSize());
                        var key = arena.allocateFrom("file");
                        for (int i = 0; i < count; i++) {
                            MemorySegment pattern = patterns.getAtIndex(ADDRESS, i);
                            if (pattern.equals(NULL))
                                continue;
                            String path = property(pattern, key);
                            if (path != null)
                                files.add(Path.of(path));
                        }
                    }
                }
                return new FontConfig(List.copyOf(files), aliases(config));
            } finally {
                destroy.invokeExact(config);
            }
        }

        private Map<String, String> aliases(MemorySegment config) throws Throwable {
            var parse = function("FcNameParse", FunctionDescriptor.of(ADDRESS, ADDRESS));
            var substitute = function("FcConfigSubstitute",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
            var defaults = function("FcDefaultSubstitute", FunctionDescriptor.ofVoid(ADDRESS));
            var match = function("FcFontMatch", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, ADDRESS));
            var result = arena.allocate(JAVA_INT);
            var families = new LinkedHashMap<String, String>();
            var key = arena.allocateFrom("family");
            for (String alias : List.of("sans-serif", "serif", "monospace")) {
                MemorySegment pattern = (MemorySegment) parse.invokeExact(arena.allocateFrom(alias));
                if (pattern.equals(NULL))
                    continue;
                try {
                    if ((int) substitute.invokeExact(config, pattern, 0) == 0)
                        continue;
                    defaults.invokeExact(pattern);
                    MemorySegment matched = (MemorySegment) match.invokeExact(config, pattern, result);
                    if (matched.equals(NULL))
                        continue;
                    try {
                        String family = property(matched, key);
                        if (family != null)
                            families.put(alias, family);
                    } finally {
                        destroyPattern.invokeExact(matched);
                    }
                } finally {
                    destroyPattern.invokeExact(pattern);
                }
            }
            return Map.copyOf(families);
        }
    }
}
