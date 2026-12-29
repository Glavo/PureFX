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

import org.glavo.purefx.internal.font.FontDirectoryScanner.Entry;
import org.glavo.purefx.internal.font.FontStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/// macOS font discovery using CoreText and CoreFoundation without loading AppKit (macOS 10.5+).
@NotNullByDefault
public final class MacOSFontDiscovery {
    /// CoreFoundation UTF-8 encoding identifier (`kCFStringEncodingUTF8`).
    private static final int CF_STRING_ENCODING_UTF8 = 0x08000100;

    /// CoreFoundation POSIX path style (`kCFURLPOSIXPathStyle`).
    private static final long CF_URL_POSIX_PATH_STYLE = 0L;

    /// CoreFoundation numeric types (`kCFNumberSInt32Type`, `kCFNumberFloat64Type`).
    private static final long CF_NUMBER_SINT32 = 3L;
    private static final long CF_NUMBER_FLOAT64 = 6L;

    /// CoreText UI font type (`kCTFontUIFontSystem`).
    private static final int CT_UI_FONT_SYSTEM = 2;

    /// CoreText symbolic trait bit masks.
    private static final int TRAIT_ITALIC = 1 << 0;
    private static final int TRAIT_BOLD = 1 << 1;
    private static final int TRAIT_EXPANDED = 1 << 5;
    private static final int TRAIT_CONDENSED = 1 << 6;
    private static final int TRAIT_MONOSPACE = 1 << 10;

    /// Piecewise Apple weight trait stops paired with OpenType OS/2 weight classes.
    private static final double[][] WEIGHT_STOPS = {
        { -0.8, 100 }, { -0.6, 200 }, { -0.4, 300 }, { 0.0, 400 },
        { 0.23, 500 }, { 0.3, 600 }, { 0.4, 700 }, { 0.56, 800 }, { 0.62, 900 }
    };

    /// Static macOS fallback paths aligned with upstream `CTFactory`.
    private static final List<Path> STATIC_FALLBACKS = List.of(
            Path.of("/System/Library/Fonts/Hiragino Sans GB.ttc"),
            Path.of("/System/Library/Fonts/PingFang.ttc"),
            Path.of("/System/Library/Fonts/Supplemental/Songti.ttc"),
            Path.of("/System/Library/Fonts/AppleSDGothicNeo.ttc"),
            Path.of("/System/Library/Fonts/Apple Symbols.ttf"),
            Path.of("/System/Library/Fonts/Apple Color Emoji.ttc"),
            Path.of("/System/Library/Fonts/STHeiti Light.ttc"),
            Path.of("/System/Library/Fonts/LastResort.otf"));

    /// Ordered fallback font candidate referencing a file lazily opened only when needed.
    @NotNullByDefault
    public record Fallback(@Nullable String name, Path path) {}

    /// Detached native font discovery snapshot returned to `PureSystemFontDiscovery`.
    @NotNullByDefault
    public record Result(
            @Unmodifiable List<Entry> faces,
            @Unmodifiable Map<String, String> aliases,
            @Unmodifiable List<Fallback> fallbacks) {}

    private MacOSFontDiscovery() {}

    /// Maps CoreText symbolic and continuous traits to an OpenType `FontStyle`.
    public static FontStyle mapCoreTextStyle(int symbolicTraits, double weightTrait,
            double slantTrait, double widthTrait) {
        int weight = mapWeight(weightTrait, (symbolicTraits & TRAIT_BOLD) != 0);
        boolean italic = (symbolicTraits & TRAIT_ITALIC) != 0;
        boolean oblique = !italic && Double.isFinite(slantTrait) && slantTrait > 0.05;
        boolean monospace = (symbolicTraits & TRAIT_MONOSPACE) != 0;
        int width = mapWidth(widthTrait, (symbolicTraits & TRAIT_CONDENSED) != 0,
                (symbolicTraits & TRAIT_EXPANDED) != 0);
        return new FontStyle(weight, width, italic, oblique, monospace);
    }

    private static int mapWeight(double weightTrait, boolean boldFlag) {
        if (!Double.isFinite(weightTrait))
            return boldFlag ? 700 : 400;
        if (weightTrait <= WEIGHT_STOPS[0][0])
            return (int) WEIGHT_STOPS[0][1];
        for (int i = 1; i < WEIGHT_STOPS.length; i++) {
            double hi = WEIGHT_STOPS[i][0];
            if (weightTrait <= hi) {
                double lo = WEIGHT_STOPS[i - 1][0];
                double otLo = WEIGHT_STOPS[i - 1][1];
                double otHi = WEIGHT_STOPS[i][1];
                int mapped = (int) Math.round(otLo + (weightTrait - lo) * (otHi - otLo) / (hi - lo));
                return Math.clamp(mapped, 100, 900);
            }
        }
        return (int) WEIGHT_STOPS[WEIGHT_STOPS.length - 1][1];
    }

    private static int mapWidth(double widthTrait, boolean condensedFlag, boolean expandedFlag) {
        if (Double.isFinite(widthTrait) && Math.abs(widthTrait) > 1e-4) {
            if (widthTrait <= -0.45)
                return 1;
            if (widthTrait <= -0.30)
                return 2;
            if (widthTrait <= -0.15)
                return 3;
            if (widthTrait <= -0.05)
                return 4;
            if (widthTrait < 0.05)
                return 5;
            if (widthTrait < 0.15)
                return 6;
            if (widthTrait < 0.30)
                return 7;
            if (widthTrait < 0.45)
                return 8;
            return 9;
        }
        if (condensedFlag)
            return 3;
        if (expandedFlag)
            return 7;
        return 5;
    }

    private static boolean available() {
        return System.getProperty("os.name", "").startsWith("Mac") && ADDRESS.byteSize() == 8
                && MacOSFontDiscovery.class.getModule().isNativeAccessEnabled();
    }

    public static float systemFontSize() {
        if (!available())
            return 13f;
        try {
            var font = (MemorySegment) Native.CT_UI_FONT.invokeExact(CT_UI_FONT_SYSTEM, 0.0, NULL);
            if (font.equals(NULL))
                return 13f;
            try {
                float size = (float) (double) Native.CT_FONT_SIZE.invokeExact(font);
                return size > 0 && Float.isFinite(size) ? size : 13f;
            } finally {
                Native.CF_RELEASE.invokeExact(font);
            }
        } catch (VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable unavailable) {
            return 13f;
        }
    }

    /// Queries macOS CoreText for installed fonts and cascade fallbacks without opening font files.
    public static @Nullable Result discover() {
        if (!available())
            return null;
        try (var arena = Arena.ofConfined()) {
            return read(arena);
        } catch (VirtualMachineError fatal) {
            throw fatal;
        } catch (Throwable unavailable) {
            return null;
        }
    }

    @SuppressWarnings("restricted")
    private static @Nullable Result read(Arena arena) throws Throwable {
        var faces = new ArrayList<Entry>();
        var seen = new HashSet<String>();
        var collection = (MemorySegment) Native.CT_COLLECTION_AVAILABLE.invokeExact(NULL);
        if (collection.equals(NULL))
            return null;
        try {
            var descriptors = (MemorySegment) Native.CT_COLLECTION_DESCRIPTORS.invokeExact(collection);
            if (!descriptors.equals(NULL)) {
                try {
                    long count = (long) Native.CF_ARRAY_COUNT.invokeExact(descriptors);
                    for (long i = 0; i < count; i++) {
                        var desc = (MemorySegment) Native.CF_ARRAY_VALUE.invokeExact(descriptors, i);
                        if (desc.equals(NULL))
                            continue;
                        @Nullable
                        Entry entry = readDescriptor(desc, arena);
                        if (entry == null)
                            continue;
                        String key = entry.fullName().toLowerCase(Locale.ROOT) + "\0" + entry.filePath();
                        if (seen.add(key))
                            faces.add(entry);
                    }
                } finally {
                    Native.CF_RELEASE.invokeExact(descriptors);
                }
            }
        } finally {
            Native.CF_RELEASE.invokeExact(collection);
        }

        var aliases = new LinkedHashMap<String, String>();
        var fallbacks = new ArrayList<Fallback>();
        var seenFallbacks = new HashSet<String>();
        var uiFont = (MemorySegment) Native.CT_UI_FONT.invokeExact(CT_UI_FONT_SYSTEM, 0.0, NULL);
        if (!uiFont.equals(NULL)) {
            try {
                @Nullable
                String uiFamily = copyString(Native.CT_FONT_COPY_ATTR, uiFont, Native.KEY_FAMILY, arena);
                @Nullable
                Path uiPath = copyPath(Native.CT_FONT_COPY_ATTR, uiFont, Native.KEY_URL, arena);
                if (uiFamily != null && !uiFamily.isBlank()) {
                    aliases.put("system", uiFamily);
                    if (uiPath != null && faces.stream().noneMatch(e -> e.familyName().equalsIgnoreCase(uiFamily))) {
                        String uiDisplay = copyString(Native.CT_FONT_COPY_ATTR, uiFont, Native.KEY_DISPLAY_NAME, arena);
                        String uiPs = copyString(Native.CT_FONT_COPY_ATTR, uiFont, Native.KEY_NAME, arena);
                        String full = uiDisplay == null || uiDisplay.isBlank() ? uiFamily : uiDisplay;
                        String ps = uiPs == null || uiPs.isBlank() ? full : uiPs;
                        faces.add(0, new Entry(uiFamily, new FontStyle(400, 5, false, false, false),
                                uiPath, isCollection(uiPath) ? -1 : 0, 0, 0, 0,
                                false, false, false, List.of(), full, ps));
                    }
                }
                if (Native.CT_CASCADE_LIST != null) {
                    var cascade = (MemorySegment) Native.CT_CASCADE_LIST.invokeExact(uiFont, NULL);
                    if (!cascade.equals(NULL)) {
                        try {
                            long count = (long) Native.CF_ARRAY_COUNT.invokeExact(cascade);
                            for (long i = 0; i < count; i++) {
                                var desc = (MemorySegment) Native.CF_ARRAY_VALUE.invokeExact(cascade, i);
                                if (desc.equals(NULL))
                                    continue;
                                @Nullable
                                Path path = copyPath(Native.CT_DESC_COPY_ATTR, desc, Native.KEY_URL, arena);
                                if (path == null)
                                    continue;
                                @Nullable
                                String name = copyString(Native.CT_DESC_COPY_ATTR, desc, Native.KEY_DISPLAY_NAME,
                                        arena);
                                addFallback(fallbacks, seenFallbacks, new Fallback(name, path));
                            }
                        } finally {
                            Native.CF_RELEASE.invokeExact(cascade);
                        }
                    }
                }
            } finally {
                Native.CF_RELEASE.invokeExact(uiFont);
            }
        }

        for (Path path : STATIC_FALLBACKS) {
            if (Files.isRegularFile(path))
                addFallback(fallbacks, seenFallbacks, new Fallback(null, path));
        }
        return faces.isEmpty() ? null : new Result(List.copyOf(faces), Map.copyOf(aliases), List.copyOf(fallbacks));
    }

    private static @Nullable Entry readDescriptor(MemorySegment desc, Arena arena) throws Throwable {
        @Nullable
        Path path = copyPath(Native.CT_DESC_COPY_ATTR, desc, Native.KEY_URL, arena);
        if (path == null)
            return null;
        @Nullable
        String family = copyString(Native.CT_DESC_COPY_ATTR, desc, Native.KEY_FAMILY, arena);
        if (family == null || family.isBlank())
            return null;
        @Nullable
        String display = copyString(Native.CT_DESC_COPY_ATTR, desc, Native.KEY_DISPLAY_NAME, arena);
        @Nullable
        String ps = copyString(Native.CT_DESC_COPY_ATTR, desc, Native.KEY_NAME, arena);
        String full = display == null || display.isBlank() ? family : display;
        String postScript = ps == null || ps.isBlank() ? full : ps;
        FontStyle style = readStyle(desc, arena);
        return new Entry(family, style, path, isCollection(path) ? -1 : 0, 0, 0, 0,
                false, false, false, List.of(), full, postScript);
    }

    private static FontStyle readStyle(MemorySegment desc, Arena arena) throws Throwable {
        var traits = (MemorySegment) Native.CT_DESC_COPY_ATTR.invokeExact(desc, Native.KEY_TRAITS);
        if (traits.equals(NULL))
            return new FontStyle(400, 5, false, false, false);
        try {
            int symbolic = dictInt(traits, Native.KEY_SYMBOLIC, 0, arena);
            double weight = dictDouble(traits, Native.KEY_WEIGHT, Double.NaN, arena);
            double slant = dictDouble(traits, Native.KEY_SLANT, 0.0, arena);
            double width = dictDouble(traits, Native.KEY_WIDTH, 0.0, arena);
            return mapCoreTextStyle(symbolic, weight, slant, width);
        } finally {
            Native.CF_RELEASE.invokeExact(traits);
        }
    }

    private static int dictInt(MemorySegment dict, MemorySegment key, int fallback, Arena arena) throws Throwable {
        var number = (MemorySegment) Native.CF_DICT_VALUE.invokeExact(dict, key);
        if (number.equals(NULL))
            return fallback;
        var out = arena.allocate(JAVA_INT);
        return (byte) Native.CF_NUMBER_VALUE.invokeExact(number, CF_NUMBER_SINT32, out) != 0
                ? out.get(JAVA_INT, 0)
                : fallback;
    }

    private static double dictDouble(MemorySegment dict, MemorySegment key, double fallback, Arena arena)
            throws Throwable {
        var number = (MemorySegment) Native.CF_DICT_VALUE.invokeExact(dict, key);
        if (number.equals(NULL))
            return fallback;
        var out = arena.allocate(JAVA_DOUBLE);
        return (byte) Native.CF_NUMBER_VALUE.invokeExact(number, CF_NUMBER_FLOAT64, out) != 0
                ? out.get(JAVA_DOUBLE, 0)
                : fallback;
    }

    private static @Nullable String copyString(MethodHandle copyAttr, MemorySegment target, MemorySegment key,
            Arena arena) throws Throwable {
        var ref = (MemorySegment) copyAttr.invokeExact(target, key);
        if (ref.equals(NULL))
            return null;
        try {
            return cfString(ref, arena);
        } finally {
            Native.CF_RELEASE.invokeExact(ref);
        }
    }

    private static @Nullable Path copyPath(MethodHandle copyAttr, MemorySegment target, MemorySegment key, Arena arena)
            throws Throwable {
        var url = (MemorySegment) copyAttr.invokeExact(target, key);
        if (url.equals(NULL))
            return null;
        try {
            var pathRef = (MemorySegment) Native.CF_URL_PATH.invokeExact(url, CF_URL_POSIX_PATH_STYLE);
            if (pathRef.equals(NULL))
                return null;
            try {
                @Nullable
                String text = cfString(pathRef, arena);
                if (text == null || text.isBlank())
                    return null;
                try {
                    return Path.of(text);
                } catch (InvalidPathException ignored) {
                    return null;
                }
            } finally {
                Native.CF_RELEASE.invokeExact(pathRef);
            }
        } finally {
            Native.CF_RELEASE.invokeExact(url);
        }
    }

    private static @Nullable String cfString(MemorySegment ref, Arena arena) throws Throwable {
        long chars = (long) Native.CF_STRING_LENGTH.invokeExact(ref);
        if (chars < 0 || chars > 65536)
            return null;
        long maxBytes = (long) Native.CF_STRING_MAX_SIZE.invokeExact(chars, CF_STRING_ENCODING_UTF8) + 1;
        if (maxBytes <= 0 || maxBytes > 262144)
            return null;
        var buffer = arena.allocate(maxBytes);
        if ((byte) Native.CF_STRING_C_STRING.invokeExact(ref, buffer, maxBytes, CF_STRING_ENCODING_UTF8) == 0)
            return null;
        return buffer.getString(0);
    }

    private static void addFallback(List<Fallback> list, Set<String> seen, Fallback fb) {
        String key = (fb.name == null ? "" : fb.name.toLowerCase(Locale.ROOT)) + "\0" + fb.path;
        if (seen.add(key))
            list.add(fb);
    }

    private static boolean isCollection(Path path) {
        String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".ttc") || lower.endsWith(".otc") || lower.endsWith(".dfont");
    }

    /// Lazy CoreFoundation and CoreText bindings. Never loads AppKit.
    @SuppressWarnings("restricted")
    private static final class Native {
        private static final SymbolLookup CF = SymbolLookup.libraryLookup(
                "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", Arena.global());
        private static final SymbolLookup CT = SymbolLookup.libraryLookup(
                "/System/Library/Frameworks/CoreText.framework/CoreText", Arena.global());

        static final MethodHandle CF_RELEASE = link(CF, "CFRelease", FunctionDescriptor.ofVoid(ADDRESS));
        static final MethodHandle CF_ARRAY_COUNT = link(CF, "CFArrayGetCount",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS));
        static final MethodHandle CF_ARRAY_VALUE = link(CF, "CFArrayGetValueAtIndex",
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG));
        static final MethodHandle CF_DICT_VALUE = link(CF, "CFDictionaryGetValue",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle CF_NUMBER_VALUE = link(CF, "CFNumberGetValue",
                FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_LONG, ADDRESS));
        static final MethodHandle CF_URL_PATH = link(CF, "CFURLCopyFileSystemPath",
                FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG));
        static final MethodHandle CF_STRING_LENGTH = link(CF, "CFStringGetLength",
                FunctionDescriptor.of(JAVA_LONG, ADDRESS));
        static final MethodHandle CF_STRING_MAX_SIZE = link(CF, "CFStringGetMaximumSizeForEncoding",
                FunctionDescriptor.of(JAVA_LONG, JAVA_LONG, JAVA_INT));
        static final MethodHandle CF_STRING_C_STRING = link(CF, "CFStringGetCString",
                FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, JAVA_LONG, JAVA_INT));

        static final MethodHandle CT_COLLECTION_AVAILABLE = link(CT, "CTFontCollectionCreateFromAvailableFonts",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle CT_COLLECTION_DESCRIPTORS = link(CT, "CTFontCollectionCreateMatchingFontDescriptors",
                FunctionDescriptor.of(ADDRESS, ADDRESS));
        static final MethodHandle CT_DESC_COPY_ATTR = link(CT, "CTFontDescriptorCopyAttribute",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        static final MethodHandle CT_UI_FONT = link(CT, "CTFontCreateUIFontForLanguage",
                FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_DOUBLE, ADDRESS));
        static final MethodHandle CT_FONT_SIZE = link(CT, "CTFontGetSize", FunctionDescriptor.of(JAVA_DOUBLE, ADDRESS));
        static final MethodHandle CT_FONT_COPY_ATTR = link(CT, "CTFontCopyAttribute",
                FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        static final @Nullable MethodHandle CT_CASCADE_LIST = CT.find("CTFontCopyDefaultCascadeListForLanguages")
                .map(addr -> link(addr, FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS)))
                .orElse(null);

        static final MemorySegment KEY_URL = constant("kCTFontURLAttribute");
        static final MemorySegment KEY_NAME = constant("kCTFontNameAttribute");
        static final MemorySegment KEY_DISPLAY_NAME = constant("kCTFontDisplayNameAttribute");
        static final MemorySegment KEY_FAMILY = constant("kCTFontFamilyNameAttribute");
        static final MemorySegment KEY_TRAITS = constant("kCTFontTraitsAttribute");
        static final MemorySegment KEY_SYMBOLIC = constant("kCTFontSymbolicTrait");
        static final MemorySegment KEY_WEIGHT = constant("kCTFontWeightTrait");
        static final MemorySegment KEY_SLANT = constant("kCTFontSlantTrait");
        static final MemorySegment KEY_WIDTH = constant("kCTFontWidthTrait");

        private static MethodHandle link(SymbolLookup lookup, String name, FunctionDescriptor descriptor) {
            return link(lookup.find(name).orElseThrow(), descriptor);
        }

        private static MethodHandle link(MemorySegment address, FunctionDescriptor descriptor) {
            return Linker.nativeLinker().downcallHandle(address, descriptor);
        }

        private static MemorySegment constant(String name) {
            return CT.find(name).orElseThrow().reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
        }
    }
}
