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

package org.glavo.purefx.internal.font.fx;

import org.glavo.purefx.internal.ffi.FontConfig;
import org.glavo.purefx.internal.font.FontDirectoryScanner;
import org.glavo.purefx.internal.font.FontDirectoryScanner.Entry;
import org.glavo.purefx.internal.glass.macos.internal.MacOSFontDiscovery;
import org.glavo.purefx.internal.glass.win32.internal.Win32Appearance;
import org.glavo.purefx.internal.glass.win32.internal.Win32FontDiscovery;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

record PureSystemFontDiscovery(
        List<Entry> faces,
        Map<String, String> aliases,
        List<FallbackEntry> osFallbacks,
        List<Path> unmappedFiles,
        boolean excludeDotNames) {
    record FallbackEntry(@Nullable String name, Path path) {}

    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    private static final boolean WINDOWS = OS.startsWith("windows");
    private static final boolean MAC = OS.startsWith("mac");

    PureSystemFontDiscovery(List<Entry> faces, Map<String, String> aliases) {
        this(faces, aliases, List.of(), List.of(), false);
    }

    static boolean isWindows() {
        return WINDOWS;
    }

    static Path systemDirectory() {
        if (WINDOWS)
            return Path.of(System.getenv().getOrDefault("WINDIR", "C:\\Windows"), "Fonts");
        return Path.of(MAC ? "/System/Library/Fonts" : "/usr/share/fonts");
    }

    static List<Path> systemDirectories() {
        List<Path> roots = new ArrayList<>();
        roots.add(systemDirectory());
        String home = System.getProperty("user.home");
        if (WINDOWS) {
            String local = System.getenv("LOCALAPPDATA");
            if (local != null)
                roots.add(Path.of(local, "Microsoft", "Windows", "Fonts"));
        } else if (MAC) {
            // The recursive scan includes Supplemental.
            roots.add(Path.of("/Library/Fonts"));
            if (home != null)
                roots.add(Path.of(home, "Library/Fonts"));
        } else {
            roots.add(Path.of("/usr/local/share/fonts"));
            String data = System.getenv("XDG_DATA_HOME");
            if (data != null && !data.isBlank())
                roots.add(Path.of(data, "fonts"));
            if (home != null) {
                roots.add(Path.of(home, ".local/share/fonts"));
                roots.add(Path.of(home, ".fonts"));
            }
        }
        return roots;
    }

    static Map<String, String> windowsAliases() {
        String family = Win32Appearance.messageFontFamily();
        return family == null ? Map.of() : Map.of("system", family);
    }

    private static List<Entry> customFontDirEntries() {
        String custom = System.getProperty("prism.fontdir");
        if (custom == null || custom.isBlank())
            return List.of();
        try {
            Path dir = Path.of(custom);
            if (!Files.isDirectory(dir))
                return List.of();
            return FontDirectoryScanner.scan(dir);
        } catch (InvalidPathException ignored) {
            return List.of();
        }
    }

    private static PureSystemFontDiscovery withCustomEntries(PureSystemFontDiscovery base, List<Entry> custom) {
        if (custom.isEmpty())
            return base;
        var merged = new ArrayList<Entry>(custom.size() + base.faces.size());
        merged.addAll(custom);
        merged.addAll(base.faces);
        return new PureSystemFontDiscovery(List.copyOf(merged), base.aliases, base.osFallbacks,
                base.unmappedFiles, base.excludeDotNames);
    }

    static PureSystemFontDiscovery discover() {
        List<Entry> custom = customFontDirEntries();
        PureSystemFontDiscovery base;
        if ("web".equalsIgnoreCase(System.getProperty("glass.platform", "").strip())) {
            base = new PureSystemFontDiscovery(FontDirectoryScanner.scan(systemDirectories().toArray(Path[]::new)),
                    WINDOWS ? windowsAliases() : Map.of());
        } else if (WINDOWS) {
            var nativeResult = Win32FontDiscovery.discover();
            if (nativeResult != null && !nativeResult.faces().isEmpty()) {
                var fallbacks = nativeResult.fallbacks().stream()
                        .map(fb -> new FallbackEntry(fb.name(), fb.path()))
                        .toList();
                base = new PureSystemFontDiscovery(nativeResult.faces(), nativeResult.aliases(),
                        fallbacks, nativeResult.unmappedFiles(), false);
            } else {
                base = new PureSystemFontDiscovery(
                        FontDirectoryScanner.scan(systemDirectories().toArray(Path[]::new)),
                        windowsAliases());
            }
        } else if (MAC) {
            var nativeResult = MacOSFontDiscovery.discover();
            if (nativeResult != null && !nativeResult.faces().isEmpty()) {
                var fallbacks = nativeResult.fallbacks().stream()
                        .map(fb -> new FallbackEntry(fb.name(), fb.path()))
                        .toList();
                base = new PureSystemFontDiscovery(nativeResult.faces(), nativeResult.aliases(),
                        fallbacks, List.of(), true);
            } else {
                base = new PureSystemFontDiscovery(
                        FontDirectoryScanner.scan(systemDirectories().toArray(Path[]::new)),
                        Map.of(), List.of(), List.of(), true);
            }
        } else if (OS.equals("linux") || OS.equals("freebsd")) {
            var config = FontConfig.query(OS.equals("freebsd"));
            if (!config.faces().isEmpty()) {
                var fallbacks = config.fallbacks().stream()
                        .map(fb -> new FallbackEntry(fb.name(), fb.path()))
                        .toList();
                base = new PureSystemFontDiscovery(config.faces(), config.families(), fallbacks, List.of(), false);
            } else {
                base = new PureSystemFontDiscovery(
                        FontDirectoryScanner.scan(systemDirectories().toArray(Path[]::new)),
                        Map.of());
            }
        } else {
            base = new PureSystemFontDiscovery(
                    FontDirectoryScanner.scan(systemDirectories().toArray(Path[]::new)),
                    Map.of());
        }
        return withCustomEntries(base, custom);
    }

    List<String> candidates(String alias) {
        var names = new ArrayList<String>();
        String configured = aliases.get(alias);
        if (configured == null && alias.equals("system"))
            configured = aliases.get("sans-serif");
        if (configured != null)
            names.add(configured);
        switch (alias) {
            case "system", "sans-serif" -> {
                if (WINDOWS) {
                    if (alias.equals("system"))
                        names.addAll(List.of("Segoe UI", "Tahoma"));
                    names.add("Arial");
                } else if (MAC) {
                    names.addAll(List.of(".SF NS", "SF Pro", "SF Pro Text", "Helvetica Neue", "Helvetica"));
                }
                names.addAll(List.of("Noto Sans", "DejaVu Sans", "Liberation Sans", "Arial"));
            }
            case "serif" ->
                names.addAll(List.of("Times New Roman", "Times", "Noto Serif", "DejaVu Serif", "Liberation Serif"));
            case "monospace" ->
                names.addAll(List.of("Consolas", "Menlo", "DejaVu Sans Mono", "Liberation Mono", "Courier New"));
        }
        return names;
    }

    static final List<String> FALLBACKS = List.of(
            "Segoe UI", "Helvetica Neue", "Arial", "Noto Sans", "DejaVu Sans", "Liberation Sans",
            "Microsoft YaHei", "Microsoft YaHei UI", "SimSun", "PingFang SC", "Hiragino Sans GB",
            "Noto Sans CJK SC", "Noto Sans SC", "WenQuanYi Zen Hei", "Yu Gothic", "Meiryo",
            "Hiragino Sans", "Noto Sans CJK JP", "Malgun Gothic", "Apple SD Gothic Neo", "Noto Sans CJK KR",
            "Segoe UI Emoji", "Apple Color Emoji", "Noto Color Emoji", "Segoe UI Symbol", "Apple Symbols",
            "Noto Sans Symbols", "Noto Sans Symbols 2", "Cambria Math", "Arial Unicode MS",
            "Nirmala UI", "Mangal", "Kohinoor Devanagari", "Noto Sans Devanagari", "Noto Sans Arabic",
            "Noto Naskh Arabic", "Noto Sans Hebrew", "Leelawadee UI", "Noto Sans Thai");
}
