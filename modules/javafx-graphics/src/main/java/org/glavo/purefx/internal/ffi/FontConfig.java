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

import org.glavo.purefx.internal.font.FontDirectoryScanner;
import org.glavo.purefx.internal.font.FontDirectoryScanner.Entry;
import org.glavo.purefx.internal.font.FontStyle;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Optional fontconfig snapshot. No pointers escape the query.
public record FontConfig(List<Entry> faces, Map<String, String> families, List<Fallback> fallbacks) {
    /// Ordered fallback font returned by `FcFontSort`.
    public record Fallback(@Nullable String name, Path path) {}

    /// Maximum fallback entries kept from `FcFontSort`.
    private static final int MAX_FALLBACKS = 64;
    /// FontConfig weight stops paired with their OpenType OS/2 weight class equivalents.
    private static final int[][] WEIGHT_STOPS = {
        { 0, 100 }, { 40, 200 }, { 50, 300 }, { 55, 350 }, { 75, 380 }, { 80, 400 },
        { 100, 500 }, { 180, 600 }, { 200, 700 }, { 205, 800 }, { 210, 900 }, { 215, 1000 }
    };

    /// Maximum localized family names inspected per pattern.
    private static final int MAX_FAMILY_NAMES = 256;

    /// Queries the system fontconfig database directly when native access is granted.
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
        return new FontConfig(List.of(), Map.of(), List.of());
    }

    /// Maps a FontConfig weight value to an OpenType weight class clamped to `[1, 1000]`.
    public static int mapWeight(int fcWeight) {
        if (fcWeight <= WEIGHT_STOPS[0][0])
            return WEIGHT_STOPS[0][1];
        for (int i = 1; i < WEIGHT_STOPS.length; i++) {
            int fcHi = WEIGHT_STOPS[i][0];
            if (fcWeight <= fcHi) {
                int fcLo = WEIGHT_STOPS[i - 1][0];
                int otLo = WEIGHT_STOPS[i - 1][1];
                int otHi = WEIGHT_STOPS[i][1];
                int mapped = otLo + Math.round((float) (fcWeight - fcLo) * (otHi - otLo) / (fcHi - fcLo));
                return Math.clamp(mapped, 1, 1000);
            }
        }
        return WEIGHT_STOPS[WEIGHT_STOPS.length - 1][1];
    }

    /// Maps a FontConfig percentage width to an OS/2 `usWidthClass` value in `[1, 9]`.
    public static int mapWidth(int fcWidth) {
        if (fcWidth <= 56)
            return 1;
        if (fcWidth <= 69)
            return 2;
        if (fcWidth <= 81)
            return 3;
        if (fcWidth <= 93)
            return 4;
        if (fcWidth <= 106)
            return 5;
        if (fcWidth <= 119)
            return 6;
        if (fcWidth <= 137)
            return 7;
        if (fcWidth <= 175)
            return 8;
        return 9;
    }

    /// Converts FontConfig style integers using `<fontconfig/fontconfig.h>` slant and spacing constants.
    public static FontStyle mapStyle(int fcWeight, int fcWidth, int fcSlant, int fcSpacing) {
        // FC_SLANT_ROMAN = 0, FC_SLANT_ITALIC = 100, FC_SLANT_OBLIQUE = 110, FC_MONO = 100.
        boolean oblique = fcSlant >= 110;
        boolean italic = fcSlant >= 100 && fcSlant < 110;
        boolean monospace = fcSpacing >= 100;
        return new FontStyle(mapWeight(fcWeight), mapWidth(fcWidth), italic, oblique, monospace);
    }

    private record FaceKey(Path file, int index) {}

    private static boolean supportedFormat(String format, String pathText) {
        if (format != null) {
            return format.equals("TrueType") || format.equals("CFF")
                    || format.equals("WOFF") || format.equals("WOFF2");
        }
        String lower = pathText.toLowerCase(Locale.ROOT);
        return lower.endsWith(".ttf") || lower.endsWith(".otf")
                || lower.endsWith(".ttc") || lower.endsWith(".otc")
                || lower.endsWith(".woff") || lower.endsWith(".woff2")
                || lower.endsWith(".dfont");
    }

    private static final class Query {
        private final Arena arena;
        private final SymbolLookup library;
        private final MethodHandle getString;
        private final MethodHandle getInteger;
        private final MethodHandle getBool;
        private final MethodHandle destroyPattern;
        private final MemorySegment output;
        private final MemorySegment intOutput;

        Query(Arena arena, boolean freeBSD) {
            this.arena = arena;
            library = SymbolLookup.libraryLookup(freeBSD ? "/usr/local/lib/libfontconfig.so" : "libfontconfig.so.1",
                    arena);
            getString = function("FcPatternGetString",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
            getInteger = function("FcPatternGetInteger",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
            getBool = function("FcPatternGetBool",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
            destroyPattern = function("FcPatternDestroy", FunctionDescriptor.ofVoid(ADDRESS));
            output = arena.allocate(ADDRESS);
            intOutput = arena.allocate(JAVA_INT);
        }

        private MethodHandle function(String name, FunctionDescriptor descriptor) {
            return Linker.nativeLinker().downcallHandle(library.find(name).orElseThrow(), descriptor);
        }

        private String stringProperty(MemorySegment pattern, MemorySegment key, int index) throws Throwable {
            if ((int) getString.invokeExact(pattern, key, index, output) != 0)
                return null;
            MemorySegment value = output.get(ADDRESS, 0);
            return value.equals(NULL) ? null : value.reinterpret(65536).getString(0);
        }

        private int intProperty(MemorySegment pattern, MemorySegment key, int fallback) throws Throwable {
            if ((int) getInteger.invokeExact(pattern, key, 0, intOutput) != 0)
                return fallback;
            return intOutput.get(JAVA_INT, 0);
        }

        private boolean boolProperty(MemorySegment pattern, MemorySegment key) throws Throwable {
            if ((int) getBool.invokeExact(pattern, key, 0, intOutput) != 0)
                return false;
            return intOutput.get(JAVA_INT, 0) != 0;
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
                var entries = new ArrayList<Entry>();
                var seen = new HashSet<FaceKey>();
                if (!set.equals(NULL)) {
                    // FcFontSet contains two ints followed by an array pointer.
                    set = set.reinterpret(8 + ADDRESS.byteSize());
                    int count = set.get(JAVA_INT, 0);
                    MemorySegment patterns = set.get(ADDRESS, 8);
                    if (count > 0 && count <= 1_000_000 && !patterns.equals(NULL)) {
                        patterns = patterns.reinterpret(count * ADDRESS.byteSize());
                        var fileKey = arena.allocateFrom("file");
                        var indexKey = arena.allocateFrom("index");
                        var familyKey = arena.allocateFrom("family");
                        var fullNameKey = arena.allocateFrom("fullname");
                        var psNameKey = arena.allocateFrom("postscriptname");
                        var weightKey = arena.allocateFrom("weight");
                        var widthKey = arena.allocateFrom("width");
                        var slantKey = arena.allocateFrom("slant");
                        var spacingKey = arena.allocateFrom("spacing");
                        var colorKey = arena.allocateFrom("color");
                        var variableKey = arena.allocateFrom("variable");
                        var formatKey = arena.allocateFrom("fontformat");
                        for (int i = 0; i < count; i++) {
                            MemorySegment pattern = patterns.getAtIndex(ADDRESS, i);
                            if (pattern.equals(NULL))
                                continue;
                            String pathText = stringProperty(pattern, fileKey, 0);
                            if (pathText == null || pathText.isBlank())
                                continue;
                            String format = stringProperty(pattern, formatKey, 0);
                            if (!supportedFormat(format, pathText))
                                continue;
                            int rawIndex = intProperty(pattern, indexKey, 0);
                            // FreeType encodes variable named instances in the upper 16 bits of the face index.
                            if (rawIndex < 0 || (rawIndex >>> 16) != 0)
                                continue;
                            Path path;
                            try {
                                path = Path.of(pathText);
                            } catch (InvalidPathException ignored) {
                                continue;
                            }
                            var key = new FaceKey(path, rawIndex);
                            if (seen.contains(key))
                                continue;
                            String primaryFamily = null;
                            var localized = new LinkedHashSet<String>();
                            for (int f = 0; f < MAX_FAMILY_NAMES; f++) {
                                String name = stringProperty(pattern, familyKey, f);
                                if (name == null)
                                    break;
                                if (name.isBlank())
                                    continue;
                                if (primaryFamily == null)
                                    primaryFamily = name;
                                localized.add(name);
                            }
                            if (primaryFamily == null) {
                                var scanned = FontDirectoryScanner.read(path);
                                if (scanned != null) {
                                    for (Entry entry : scanned) {
                                        if (seen.add(new FaceKey(entry.filePath(), entry.faceIndex())))
                                            entries.add(entry);
                                    }
                                }
                                continue;
                            }
                            seen.add(key);
                            String fullName = stringProperty(pattern, fullNameKey, 0);
                            if (fullName == null || fullName.isBlank())
                                fullName = primaryFamily;
                            String postScriptName = stringProperty(pattern, psNameKey, 0);
                            if (postScriptName == null || postScriptName.isBlank())
                                postScriptName = fullName;
                            int weight = intProperty(pattern, weightKey, 80);
                            int width = intProperty(pattern, widthKey, 100);
                            int slant = intProperty(pattern, slantKey, 0);
                            int spacing = intProperty(pattern, spacingKey, 0);
                            boolean color = boolProperty(pattern, colorKey);
                            boolean variable = boolProperty(pattern, variableKey);
                            entries.add(new Entry(primaryFamily, mapStyle(weight, width, slant, spacing),
                                    path, rawIndex, 0, 0, 0, variable, color, color,
                                    List.copyOf(localized), fullName, postScriptName));
                        }
                    }
                }
                return new FontConfig(List.copyOf(entries), aliases(config), fallbacks(config));
            } finally {
                destroy.invokeExact(config);
            }
        }

        private List<Fallback> fallbacks(MemorySegment config) throws Throwable {
            var parse = function("FcNameParse", FunctionDescriptor.of(ADDRESS, ADDRESS));
            var substitute = function("FcConfigSubstitute",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
            var defaults = function("FcDefaultSubstitute", FunctionDescriptor.ofVoid(ADDRESS));
            var sort = function("FcFontSort",
                    FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
            var destroySet = function("FcFontSetDestroy", FunctionDescriptor.ofVoid(ADDRESS));
            var result = arena.allocate(JAVA_INT);
            MemorySegment pattern = (MemorySegment) parse.invokeExact(arena.allocateFrom("sans-serif"));
            if (pattern.equals(NULL))
                return List.of();
            try {
                if ((int) substitute.invokeExact(config, pattern, 0) == 0)
                    return List.of();
                defaults.invokeExact(pattern);
                MemorySegment set = (MemorySegment) sort.invokeExact(config, pattern, 1, NULL, result);
                if (set.equals(NULL))
                    return List.of();
                try {
                    set = set.reinterpret(8 + ADDRESS.byteSize());
                    int count = set.get(JAVA_INT, 0);
                    MemorySegment patterns = set.get(ADDRESS, 8);
                    if (count <= 0 || count > 1_000_000 || patterns.equals(NULL))
                        return List.of();
                    patterns = patterns.reinterpret(count * ADDRESS.byteSize());
                    var fileKey = arena.allocateFrom("file");
                    var fullNameKey = arena.allocateFrom("fullname");
                    var familyKey = arena.allocateFrom("family");
                    var formatKey = arena.allocateFrom("fontformat");
                    var list = new ArrayList<Fallback>();
                    var seen = new HashSet<String>();
                    for (int i = 0; i < count && list.size() < MAX_FALLBACKS; i++) {
                        MemorySegment item = patterns.getAtIndex(ADDRESS, i);
                        if (item.equals(NULL))
                            continue;
                        String pathText = stringProperty(item, fileKey, 0);
                        if (pathText == null || pathText.isBlank())
                            continue;
                        String format = stringProperty(item, formatKey, 0);
                        if (!supportedFormat(format, pathText))
                            continue;
                        Path path;
                        try {
                            path = Path.of(pathText);
                        } catch (InvalidPathException ignored) {
                            continue;
                        }
                        String name = stringProperty(item, fullNameKey, 0);
                        if (name == null || name.isBlank())
                            name = stringProperty(item, familyKey, 0);
                        String dedup = (name == null ? "" : name.toLowerCase(Locale.ROOT)) + "\0" + path;
                        if (seen.add(dedup))
                            list.add(new Fallback(name, path));
                    }
                    return List.copyOf(list);
                } finally {
                    destroySet.invokeExact(set);
                }
            } finally {
                destroyPattern.invokeExact(pattern);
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
                        String family = stringProperty(matched, key, 0);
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
