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

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.font.FontDirectoryScanner;
import org.glavo.purefx.internal.font.FontDirectoryScanner.Entry;
import org.glavo.purefx.internal.font.FontStyle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.foreign.Arena;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.purefx.internal.glass.win32.internal.Call.*;

/// Windows font discovery using GDI `EnumFontFamiliesExW` and registry tables (Windows XP through Windows 11).
@NotNullByDefault
public final class Win32FontDiscovery {
    /// Registry subkey mapping base font families to linked fallback files.
    private static final String FONT_LINK_KEY = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\FontLink\\SystemLink";

    /// Matches trailing format tags appended by Windows font registration.
    private static final Pattern FORMAT_SUFFIX = Pattern.compile("(?i)\\s*\\((?:truetype|opentype|all res)\\)\\s*$");

    /// Collapses repeated spaces in legacy font names (for example UPC families).
    private static final Pattern MULTI_SPACE = Pattern.compile(" {2,}");

    /// GDI `TRUETYPE_FONTTYPE` bit inside `EnumFontFamiliesExW` callback `FontType`.
    private static final int TRUETYPE_FONTTYPE = 0x0004;

    /// GDI `DEFAULT_CHARSET`.
    private static final byte DEFAULT_CHARSET = 1;

    /// Fixed size of `LOGFONTW` (92 bytes).
    private static final long LOGFONTW_SIZE = 92;

    /// Fixed size of `ENUMLOGFONTEXW` (348 bytes, pointer-free across 32-bit and 64-bit Windows).
    private static final long ENUMLOGFONTEXW_SIZE = 348;

    /// Standard Windows fallback files appended only when installed.
    private static final List<String> STANDARD_FALLBACK_FILES = List.of(
            "msyh.ttc", "simsun.ttc", "mingliub.ttc", "seguiemj.ttf", "seguisym.ttf",
            "malgun.ttf", "YuGothR.ttc", "Nirmala.ttc", "leelawui.ttf", "cambria.ttc");

    /// Ordered fallback font candidate referencing a file lazily opened only when needed.
    @NotNullByDefault
    public record Fallback(@Nullable String name, Path path) {}

    /// Detached native font discovery snapshot returned to `PureSystemFontDiscovery`.
    @NotNullByDefault
    public record Result(
            @Unmodifiable List<Entry> faces,
            @Unmodifiable Map<String, String> aliases,
            @Unmodifiable List<Fallback> fallbacks,
            @Unmodifiable List<Path> unmappedFiles) {}

    /// One GDI-enumerated TrueType/OpenType face prior to registry pairing.
    @NotNullByDefault
    private record GdiFace(String familyName, String fullName, String styleName, FontStyle style) {}

    /// Collected GDI family names during pass 1.
    private final Set<String> familyNames = new LinkedHashSet<>();

    /// Deduplicated GDI faces collected during pass 2.
    private final Map<String, GdiFace> gdiFaces = new LinkedHashMap<>();

    /// Captures any error raised inside the native enumeration callback.
    private @Nullable Throwable failure;

    /// Resolves the Windows system Fonts directory using `WINDIR`, `SystemRoot`, or the default path.
    public static Path systemFontsDirectory() {
        @Nullable
        String root = System.getenv("WINDIR");
        if (root == null || root.isBlank())
            root = System.getenv("SystemRoot");
        if (root == null || root.isBlank())
            root = "C:\\Windows";
        return Path.of(root, "Fonts");
    }

    /// Parses raw `Fonts` registry string entries into normalized lowercase lookup keys pointing to SFNT paths.
    public static @Unmodifiable Map<String, Path> parseRegistryFonts(Map<String, String> raw, Path systemFontsDir) {
        var result = new LinkedHashMap<String, Path>();
        for (var entry : raw.entrySet()) {
            String value = entry.getValue().trim();
            if (!supportedFontFile(value))
                continue;
            Path path;
            try {
                Path parsed = Path.of(value);
                path = parsed.isAbsolute() ? parsed : systemFontsDir.resolve(parsed);
            } catch (InvalidPathException ignored) {
                continue;
            }
            String cleaned = FORMAT_SUFFIX.matcher(entry.getKey()).replaceFirst("").trim();
            for (String part : cleaned.split("&")) {
                String label = part.trim().toLowerCase(Locale.ROOT);
                if (label.isEmpty())
                    continue;
                result.put(label, path);
                if (label.endsWith(" regular")) {
                    String base = label.substring(0, label.length() - " regular".length()).trim();
                    if (!base.isEmpty())
                        result.putIfAbsent(base, path);
                }
            }
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(result));
    }

    /// Parses `FontLink\SystemLink` `REG_MULTI_SZ` lines of the form `file[,fontName[,...]]`.
    public static @Unmodifiable List<Fallback> parseFontLinkEntries(List<String> lines, Path systemFontsDir) {
        var result = new ArrayList<Fallback>();
        var seen = new HashSet<String>();
        for (String line : lines) {
            if (line.isBlank())
                continue;
            String[] parts = line.split(",");
            String fileText = parts[0].trim();
            if (!supportedFontFile(fileText))
                continue;
            Path path;
            try {
                Path parsed = Path.of(fileText);
                path = parsed.isAbsolute() ? parsed : systemFontsDir.resolve(parsed);
            } catch (InvalidPathException ignored) {
                continue;
            }
            @Nullable
            String fontName = null;
            if (parts.length > 1) {
                String candidate = parts[1].trim();
                if (!candidate.isEmpty() && !isNumeric(candidate))
                    fontName = candidate;
            }
            String key = (fontName == null ? "" : fontName.toLowerCase(Locale.ROOT)) + "\0"
                    + path.toString().toLowerCase(Locale.ROOT);
            if (seen.add(key))
                result.add(new Fallback(fontName, path));
        }
        return List.copyOf(result);
    }

    /// Discovers installed fonts via GDI and registry without reading font files on disk.
    public static @Nullable Result discover() {
        if (!WindowsABI.isSupported() || !Win32FontDiscovery.class.getModule().isNativeAccessEnabled())
            return null;
        try {
            return new Win32FontDiscovery().run();
        } catch (LinkageError | UnsupportedOperationException unavailable) {
            return null;
        }
    }

    /// Executes the four-stage GDI + registry discovery pipeline inside a confined arena.
    @SuppressWarnings("restricted")
    private @Nullable Result run() {
        Path systemFontsDir = systemFontsDirectory();
        var rawRegistry = new LinkedHashMap<String, String>();
        @Nullable
        String messageFamily = Win32Appearance.messageFontFamily();

        try (var arena = Arena.ofConfined()) {
            // Stage 1: Enumerate TrueType/OpenType faces via GDI in memory.
            MemorySegment hdc = GetDC.pointer(NULL);
            if (hdc.address() == 0)
                return null;
            try {
                var callback = MethodHandles.lookup().findVirtual(Win32FontDiscovery.class, "onFont",
                        MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class, int.class,
                                long.class));
                var stub = Linker.nativeLinker().upcallStub(MethodHandles.explicitCastArguments(
                        callback.bindTo(this), FONT_ENUM.toMethodType()), FONT_ENUM, arena, WindowsABI.options());
                var logFont = arena.allocate(LOGFONTW_SIZE, 4);
                logFont.set(JAVA_BYTE, 23, DEFAULT_CHARSET);
                EnumFontFamiliesExW.number(hdc, logFont, stub, 0L, 0);
                if (failure != null)
                    return null;
                for (String family : familyNames) {
                    logFont.fill((byte) 0);
                    logFont.set(JAVA_BYTE, 23, DEFAULT_CHARSET);
                    writeWide(logFont, 28, family, 32);
                    EnumFontFamiliesExW.number(hdc, logFont, stub, 1L, 0);
                    if (failure != null)
                        return null;
                }
            } catch (NoSuchMethodException | IllegalAccessException impossible) {
                throw new AssertionError(impossible);
            } finally {
                ReleaseDC.number(NULL, hdc);
            }

            // Stage 2: Read HKLM and HKCU Fonts registries.
            for (int hive : new int[] { Win32Registry.HKEY_LOCAL_MACHINE, Win32Registry.HKEY_CURRENT_USER }) {
                try (@Nullable
                var key = Win32Registry.open(hive, Win32Registry.FONTS_KEY, arena)) {
                    if (key != null)
                        rawRegistry.putAll(key.enumerateStringValues(arena));
                }
            }
            Map<String, Path> regMap = parseRegistryFonts(rawRegistry, systemFontsDir);
            if (gdiFaces.isEmpty() || regMap.isEmpty())
                return null;

            var installedPaths = new HashMap<String, Path>();
            for (Path path : regMap.values())
                installedPaths.putIfAbsent(pathKey(path), path);

            // Stage 3: Pure-memory pairing and collection of unmatched files for lazy resolution.
            var faces = new ArrayList<Entry>();
            var matchedKeys = new HashSet<String>();
            var matchedSingleFiles = new HashSet<String>();
            boolean hasMessageFont = messageFamily == null;

            for (GdiFace gdi : gdiFaces.values()) {
                @Nullable
                String matchedKey = findRegistryKey(gdi, regMap, systemFontsDir);
                @Nullable
                Path path = matchedKey != null ? regMap.get(matchedKey)
                        : gdi.fullName.equalsIgnoreCase("Marlett") ? installedPaths.get(pathKey(systemFontsDir.resolve("marlett.ttf")))
                                : null;
                if (path == null)
                    continue;
                if (matchedKey != null)
                    matchedKeys.add(matchedKey);
                if (!isCollection(path))
                    matchedSingleFiles.add(pathKey(path));
                int index = isCollection(path) ? -1 : 0;
                faces.add(new Entry(gdi.familyName, gdi.style, path, index, 0, 0, 0,
                        false, false, false, List.of(), gdi.fullName, gdi.fullName));
                if (messageFamily != null && gdi.familyName.equalsIgnoreCase(messageFamily))
                    hasMessageFont = true;
            }

            var unmapped = new LinkedHashSet<Path>();
            if (!hasMessageFont && messageFamily != null) {
                String msgLower = messageFamily.toLowerCase(Locale.ROOT);
                var messageFiles = new LinkedHashSet<Path>();
                for (var entry : regMap.entrySet()) {
                    String label = entry.getKey();
                    if (label.equals(msgLower) || label.startsWith(msgLower + " ") || label.startsWith(msgLower + "-")) {
                        messageFiles.add(entry.getValue());
                        matchedKeys.add(label);
                    }
                }
                for (Path msgPath : messageFiles) {
                    @Nullable
                    List<Entry> scanned = FontDirectoryScanner.read(msgPath);
                    if (scanned != null && !scanned.isEmpty()) {
                        faces.addAll(scanned);
                        if (!isCollection(msgPath))
                            matchedSingleFiles.add(pathKey(msgPath));
                        hasMessageFont = true;
                    }
                }
            }

            for (var entry : regMap.entrySet()) {
                if (matchedKeys.contains(entry.getKey()))
                    continue;
                Path path = entry.getValue();
                if (isCollection(path) || !matchedSingleFiles.contains(pathKey(path)))
                    unmapped.add(path);
            }

            // Stage 4: System alias, FontLink\SystemLink, EUDC, and standard Windows fallbacks.
            Map<String, String> aliases = messageFamily == null ? Map.of() : Map.of("system", messageFamily);
            var fallbacks = new ArrayList<Fallback>();
            var seenFallbackKeys = new HashSet<String>();
            try (@Nullable
            var linkKey = Win32Registry.open(Win32Registry.HKEY_LOCAL_MACHINE, FONT_LINK_KEY, arena)) {
                if (linkKey != null) {
                    var baseFamilies = new LinkedHashSet<String>();
                    if (messageFamily != null)
                        baseFamilies.add(messageFamily);
                    baseFamilies.add("Segoe UI");
                    baseFamilies.add("Tahoma");
                    for (String base : baseFamilies) {
                        for (Fallback fb : parseFontLinkEntries(linkKey.multiString(base, arena), systemFontsDir)) {
                            String pKey = pathKey(fb.path);
                            if (installedPaths.containsKey(pKey) || Files.isRegularFile(fb.path))
                                addFallback(fallbacks, seenFallbackKeys, fb);
                        }
                    }
                }
            }
            int acp = GetACP.number();
            if (acp > 0) {
                try (@Nullable
                var eudcKey = Win32Registry.open(Win32Registry.HKEY_CURRENT_USER, "EUDC\\" + acp, arena)) {
                    if (eudcKey != null) {
                        @Nullable
                        String eudc = eudcKey.string("SystemDefaultEUDCFont", arena);
                        if (eudc != null && !eudc.isBlank()) {
                            try {
                                Path parsed = Path.of(eudc.trim());
                                Path resolved = parsed.isAbsolute() ? parsed : systemFontsDir.resolve(parsed);
                                if (Files.isRegularFile(resolved))
                                    addFallback(fallbacks, seenFallbackKeys, new Fallback(null, resolved));
                            } catch (InvalidPathException ignored) {
                                // Skip malformed EUDC entries.
                            }
                        }
                    }
                }
            }
            for (String fileName : STANDARD_FALLBACK_FILES) {
                @Nullable
                Path installed = installedPaths.get(pathKey(systemFontsDir.resolve(fileName)));
                if (installed != null)
                    addFallback(fallbacks, seenFallbackKeys, new Fallback(null, installed));
            }
            return new Result(List.copyOf(faces), aliases, List.copyOf(fallbacks), List.copyOf(unmapped));
        }
    }

    /// GDI `FONTENUMPROCW` callback invoked per family (pass 1) or per face (pass 2).
    @SuppressWarnings("restricted")
    private int onFont(MemorySegment lpelfe, MemorySegment lpntme, int fontType, long lParam) {
        try {
            if ((fontType & TRUETYPE_FONTTYPE) == 0)
                return 1;
            var view = lpelfe.reinterpret(ENUMLOGFONTEXW_SIZE);
            String family = Win32Registry.decodeWide(view.asSlice(28, 64), 64).trim();
            if (family.isEmpty() || family.startsWith("@"))
                return 1;
            if (lParam == 0L) {
                familyNames.add(family);
                return 1;
            }
            int rawWeight = view.get(JAVA_INT, 16);
            int weight = rawWeight <= 0 ? 400 : Math.clamp(rawWeight, 100, 900);
            boolean italic = view.get(JAVA_BYTE, 20) != 0;
            boolean monospace = (view.get(JAVA_BYTE, 27) & 0x03) == 1;
            String fullName = Win32Registry.decodeWide(view.asSlice(92, 128), 128).trim();
            if (fullName.isEmpty())
                fullName = family;
            String styleName = Win32Registry.decodeWide(view.asSlice(220, 64), 64).trim();
            String styleLower = styleName.toLowerCase(Locale.ROOT);
            String fullLower = fullName.toLowerCase(Locale.ROOT);
            boolean oblique = !italic && styleLower.contains("oblique");
            int width = (styleLower.contains("condensed") || styleLower.contains("narrow")
                    || fullLower.contains("condensed") || fullLower.contains("narrow"))
                            ? 3
                            : (styleLower.contains("expanded") || fullLower.contains("expanded")) ? 7 : 5;
            gdiFaces.putIfAbsent(fullLower,
                    new GdiFace(family, fullName, styleName, new FontStyle(weight, width, italic, oblique, monospace)));
            return 1;
        } catch (Throwable error) {
            failure = error;
            return 0;
        }
    }

    /// Matches a GDI face against normalized registry keys using OpenJFX's `resolveWindowsFonts` heuristics.
    private static @Nullable String findRegistryKey(GdiFace gdi, Map<String, Path> regMap, Path systemFontsDir) {
        String fullLower = gdi.fullName.toLowerCase(Locale.ROOT);
        if (regMap.containsKey(fullLower))
            return fullLower;
        String withRegular = fullLower + " regular";
        if (regMap.containsKey(withRegular))
            return withRegular;
        String collapsed = MULTI_SPACE.matcher(fullLower).replaceAll(" ");
        if (!collapsed.equals(fullLower) && regMap.containsKey(collapsed))
            return collapsed;
        if (!gdi.styleName.isEmpty()) {
            String combined = (gdi.familyName + " " + gdi.styleName).trim().toLowerCase(Locale.ROOT);
            if (regMap.containsKey(combined))
                return combined;
            String combinedCollapsed = MULTI_SPACE.matcher(combined).replaceAll(" ");
            if (!combinedCollapsed.equals(combined) && regMap.containsKey(combinedCollapsed))
                return combinedCollapsed;
        }
        if (gdi.styleName.equalsIgnoreCase("Regular") || gdi.styleName.isEmpty()) {
            String familyLower = gdi.familyName.toLowerCase(Locale.ROOT);
            if (regMap.containsKey(familyLower))
                return familyLower;
        }
        return null;
    }

    /// Adds a fallback entry if its `(name, path)` pair has not already been recorded.
    private static void addFallback(List<Fallback> target, Set<String> seen, Fallback fallback) {
        String nameKey = fallback.name == null ? "" : fallback.name.toLowerCase(Locale.ROOT);
        String pKey = pathKey(fallback.path);
        String key = nameKey.isEmpty() ? "\0" + pKey : nameKey + "\0" + pKey;
        if (seen.add(key) && (nameKey.isEmpty() || seen.add("\0" + pKey)))
            target.add(fallback);
    }

    /// Writes a NUL-terminated UTF-16LE string into a fixed-capacity buffer slot.
    private static void writeWide(MemorySegment buffer, long offset, String text, int maxChars) {
        int count = Math.min(text.length(), maxChars - 1);
        byte[] bytes = text.substring(0, count).getBytes(StandardCharsets.UTF_16LE);
        MemorySegment.copy(bytes, 0, buffer, JAVA_BYTE, offset, bytes.length);
        buffer.set(JAVA_BYTE, offset + bytes.length, (byte) 0);
        buffer.set(JAVA_BYTE, offset + bytes.length + 1, (byte) 0);
    }

    private static String pathKey(Path path) {
        return path.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
    }

    private static boolean isCollection(Path path) {
        String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return lower.endsWith(".ttc") || lower.endsWith(".otc");
    }

    private static boolean supportedFontFile(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".ttf") || lower.endsWith(".otf")
                || lower.endsWith(".ttc") || lower.endsWith(".otc");
    }

    private static boolean isNumeric(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9')
                return false;
        }
        return !text.isEmpty();
    }
}
