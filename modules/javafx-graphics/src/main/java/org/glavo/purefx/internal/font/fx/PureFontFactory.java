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

import com.sun.javafx.font.FontFallbackInfo;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.PGFont;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.text.GlyphLayout;
import org.glavo.purefx.internal.font.FontCollection;
import org.glavo.purefx.internal.font.FontDirectoryScanner;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.FontIndexCache;
import org.glavo.purefx.internal.font.FontStyle;
import org.glavo.purefx.internal.font.internal.SFNT;
import org.glavo.purefx.internal.glass.win32.internal.Win32Registry;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public final class PureFontFactory extends PrismFontFactory {
    private record FaceKey(Path path, int index) {}

    private final Map<String, List<Face>> families = new LinkedHashMap<>();
    private final Map<String, Face> names = new HashMap<>();
    private final Map<String, List<Face>> byFile = new HashMap<>();
    private final Map<FaceKey, Face> byKey = new HashMap<>();
    private final Map<Path, FontCollection> collections = new HashMap<>();
    private final Map<PureFontFile, FontResource> composites = new IdentityHashMap<>();
    private final Map<String, PureFontFile> embedded = new LinkedHashMap<>();
    private PureSystemFontDiscovery system;
    private CompletableFuture<PureSystemFontDiscovery> pendingDiscovery;
    private PureFontFile missing;

    public PureFontFactory() {}

    /// Isolated directory set for applications without a system font service.
    public PureFontFactory(List<Path> directories) {
        index(new PureSystemFontDiscovery(FontDirectoryScanner.scan(directories.toArray(Path[]::new)), Map.of()));
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public String getSystemFontDir() {
        return PureSystemFontDiscovery.systemDirectory().toString();
    }

    @Override
    protected synchronized void registerAllSystemFonts() {
        if (system != null)
            return;
        var cache = FontIndexCache.systemDefault();
        if (!PureSystemFontDiscovery.isWindows() || !cache.isEnabled() || cache.hasReadableCache()) {
            index(PureSystemFontDiscovery.discover());
            return;
        }
        var aliases = PureSystemFontDiscovery.windowsAliases();
        var registry = Win32Registry.installedFontFiles();
        if (!registry.isEmpty()) {
            var seedFiles = matchSeedFiles(aliases, registry);
            var seedEntries = FontIndexCache.readFiles(seedFiles);
            if (!seedEntries.isEmpty()) {
                index(new PureSystemFontDiscovery(seedEntries, aliases));
                var future = new CompletableFuture<PureSystemFontDiscovery>();
                pendingDiscovery = future;
                Thread.ofPlatform()
                        .daemon(true)
                        .name("PureFX-Font-Indexer")
                        .priority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1))
                        .start(() -> {
                            try {
                                future.complete(PureSystemFontDiscovery.discover(cache, aliases));
                            } catch (Throwable failure) {
                                future.completeExceptionally(failure);
                            }
                        });
                return;
            }
        }
        index(PureSystemFontDiscovery.discover(cache, aliases));
    }

    /// Selects and canonicalizes registry font files covering system aliases and core fallbacks.
    private static Set<Path> matchSeedFiles(Map<String, String> aliases, Map<String, Path> registry) {
        var seedFamilies = new LinkedHashSet<String>();
        var messagePrefixes = new LinkedHashSet<String>();
        for (String family : aliases.values()) {
            String normalized = key(family);
            seedFamilies.add(normalized);
            messagePrefixes.add(normalized);
        }
        var probe = new PureSystemFontDiscovery(List.of(), aliases);
        for (String alias : List.of("system", "sans-serif", "serif", "monospace")) {
            for (String candidate : probe.candidates(alias))
                seedFamilies.add(key(candidate));
        }
        for (String fallback : PureSystemFontDiscovery.FALLBACKS)
            seedFamilies.add(key(fallback));

        var files = new LinkedHashSet<Path>();
        for (var entry : registry.entrySet()) {
            String label = entry.getKey();
            if (!matchesSeed(label, seedFamilies, messagePrefixes))
                continue;
            try {
                files.add(entry.getValue().toRealPath());
            } catch (IOException ignored) {
                // Skip stale registry entries whose backing files no longer exist.
            }
        }
        return files;
    }

    /// Matches exact family names and style variants (such as bold, italic, or hyphenated message faces).
    private static boolean matchesSeed(String label, Set<String> seedFamilies, Set<String> messagePrefixes) {
        for (String seed : seedFamilies) {
            if (label.equals(seed) || label.startsWith(seed + " "))
                return true;
        }
        for (String prefix : messagePrefixes) {
            if (label.startsWith(prefix + "-"))
                return true;
        }
        return false;
    }

    /// Merges the completed background index without blocking first-frame callers.
    private synchronized void mergeCompletedIfReady() {
        if (pendingDiscovery != null && pendingDiscovery.isDone())
            awaitFullDiscovery();
    }

    /// Waits for background full discovery to finish and merges it while preserving existing `Face` instances.
    private synchronized void awaitFullDiscovery() {
        var future = pendingDiscovery;
        if (future == null)
            return;
        pendingDiscovery = null;
        try {
            index(future.join());
        } catch (CompletionException ignored) {
            // Keep the already-indexed bootstrap faces if background scanning fails.
        }
    }

    private void index(PureSystemFontDiscovery discovery) {
        system = discovery;
        for (var entry : system.faces()) {
            var faceKey = new FaceKey(entry.filePath().toAbsolutePath().normalize(), entry.faceIndex());
            Face face = byKey.get(faceKey);
            if (face == null) {
                face = new Face(entry.familyName(), entry.fullName(), entry.style(), entry.filePath(),
                        entry.faceIndex());
                byKey.put(faceKey, face);
                byFile.computeIfAbsent(entry.filePath().toString(), _ -> new ArrayList<>()).add(face);
            }
            names.putIfAbsent(key(entry.fullName()), face);
            names.putIfAbsent(key(entry.postScriptName()), face);
            addFamily(entry.familyName(), face);
            for (String alias : entry.localizedFamilies())
                addFamily(alias, face);
        }
    }

    private void addFamily(String family, Face face) {
        var list = families.computeIfAbsent(key(family), _ -> new ArrayList<>());
        if (!list.contains(face))
            list.add(face);
    }

    private final class Face {
        final String family;
        final String name;
        final FontStyle style;
        final Path path;
        final int index;
        PureFontFile resource;
        boolean failed;

        Face(String family, String name, FontStyle style, Path path, int index) {
            this.family = family;
            this.name = name;
            this.style = style;
            this.path = path;
            this.index = index;
        }

        int distance(boolean bold, boolean italic) {
            int slant = (style.italic() || style.oblique()) == italic ? 0 : 1000;
            return slant + Math.abs(style.weightClass() - (bold ? 700 : 400)) + 100 * Math.abs(style.widthClass() - 5);
        }

        PureFontFile open() {
            if (resource == null && !failed) {
                try {
                    resource = createFontFile(name, path.toString(), index, true, false, false);
                } catch (IOException | RuntimeException invalid) {
                    failed = true;
                    if (debugFonts)
                        System.err.println("Cannot load " + path + ": " + invalid);
                }
            }
            return resource;
        }
    }

    @Override
    protected synchronized PureFontFile createFontFile(String name, String filename, int index,
            boolean register, boolean embedded, boolean copy) throws IOException {
        Path path = Path.of(filename);
        FontCollection collection = collections.get(path);
        if (collection == null) {
            try (var channel = FileChannel.open(path)) {
                long length = channel.size();
                if (length <= 0 || length > SFNT.LIMIT)
                    throw new IOException("Invalid font size");
                var data = channel.map(FileChannel.MapMode.READ_ONLY, 0, length, Arena.ofAuto());
                collection = FontCollection.parse(data);
                collections.put(path, collection);
            }
        }
        return new PureFontFile(collection.face(index), filename, collection.faceCount(), embedded, register);
    }

    private Face best(String family, boolean bold, boolean italic) {
        var faces = families.get(key(family));
        Face best = null;
        if (faces != null) {
            for (Face face : faces) {
                if (!face.failed && (best == null || face.distance(bold, italic) < best.distance(bold, italic))) {
                    best = face;
                }
            }
        }
        return best;
    }

    private PureFontFile physical(String family, boolean bold, boolean italic) {
        Face face;
        while ((face = best(family, bold, italic)) != null) {
            var file = face.open();
            if (file != null)
                return file;
        }
        return null;
    }

    private FontResource wrap(PureFontFile file, boolean composite) {
        return file == null || !composite ? file : composites.computeIfAbsent(file, PrismFontFactory::compositeFont);
    }

    @Override
    public synchronized FontResource getFontResource(String family, boolean bold, boolean italic, boolean composite) {
        if (family == null)
            return null;
        registerAllSystemFonts();
        mergeCompletedIfReady();
        String alias = switch (key(family)) {
            case "system" -> "system";
            case "sansserif", "sans-serif", "default", "dialog" -> "sans-serif";
            case "monospaced", "monospace", "dialoginput" -> "monospace";
            case "serif" -> "serif";
            default -> null;
        };
        if (alias == null) {
            var font = physical(family, bold, italic);
            if (font == null && pendingDiscovery != null) {
                awaitFullDiscovery();
                font = physical(family, bold, italic);
            }
            return wrap(font, composite);
        }
        for (String candidate : system.candidates(alias)) {
            var font = physical(candidate, bold, italic);
            if (font != null)
                return wrap(font, composite);
        }
        if (pendingDiscovery != null) {
            awaitFullDiscovery();
            for (String candidate : system.candidates(alias)) {
                var font = physical(candidate, bold, italic);
                if (font != null)
                    return wrap(font, composite);
            }
        }
        for (String candidate : families.keySet()) {
            var font = physical(candidate, bold, italic);
            if (font != null)
                return wrap(font, composite);
        }
        if (missing == null)
            missing = new PureFontFile(FontFace.missingGlyphFace());
        return wrap(missing, composite);
    }

    @Override
    protected FontResource getDefaultFontResource(boolean composite) {
        return getFontResource("System", false, false, composite);
    }

    @Override
    public synchronized FontResource getFontResource(String name, String file, boolean composite) {
        registerAllSystemFonts();
        mergeCompletedIfReady();
        if (file != null) {
            var faces = byFile.get(file);
            if ((faces == null || faces.isEmpty()) && pendingDiscovery != null) {
                awaitFullDiscovery();
                faces = byFile.get(file);
            }
            for (Face face : faces == null ? List.<Face>of() : faces) {
                if (name == null || name.equalsIgnoreCase(face.name)) {
                    var font = face.open();
                    // A linked file can disappear after discovery. Composite slots must remain usable.
                    return font == null ? getDefaultFontResource(composite) : wrap(font, composite);
                }
            }
            return null;
        }
        Face face = name == null ? null : names.get(key(name));
        if (face != null)
            return wrap(face.open(), composite);
        boolean hadPending = pendingDiscovery != null;
        var byFamily = getFontResource(name, false, false, composite);
        if (byFamily != null)
            return byFamily;
        if (hadPending && name != null) {
            awaitFullDiscovery();
            face = names.get(key(name));
            if (face != null)
                return wrap(face.open(), composite);
        }
        return null;
    }

    @Override
    public GlyphLayout createGlyphLayout() {
        return new PureGlyphLayout();
    }

    @Override
    public synchronized FontFallbackInfo getFallbacks(FontResource primary) {
        registerAllSystemFonts();
        mergeCompletedIfReady();
        var result = new FontFallbackInfo();
        var order = new LinkedHashSet<>(PureSystemFontDiscovery.FALLBACKS);
        for (var font : embedded.values())
            order.add(font.getFamilyName());
        for (var entry : system.faces())
            order.add(entry.familyName());
        // Prism encodes the slot in the high byte and reserves space for dynamically added faces.
        int count = 0;
        for (String family : order) {
            Face face = best(family, primary != null && primary.isBold(), primary != null && primary.isItalic());
            if (face == null || result.containsName(face.name))
                continue;
            if (primary != null && face.name.equalsIgnoreCase(primary.getFullName()))
                continue;
            result.add(face.name, face.path == null ? null : face.path.toString(), face.resource);
            if (++count == 125)
                break;
        }
        return result;
    }

    private String[] list(boolean family) {
        registerAllSystemFonts();
        awaitFullDiscovery();
        var result = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        result.addAll(logicalNames(family));
        for (var entry : system.faces())
            result.add(family ? entry.familyName() : entry.fullName());
        for (var font : embedded.values())
            result.add(family ? font.getFamilyName() : font.getFullName());
        return result.toArray(String[]::new);
    }

    @Override
    public synchronized String[] getFontFamilyNames() {
        return list(true);
    }

    @Override
    public synchronized String[] getFontFullNames() {
        return list(false);
    }

    @Override
    public synchronized String[] getFontFullNames(String family) {
        if (family == null)
            return new String[0];
        var logical = logicalFaces(family);
        if (logical != null)
            return logical.clone();
        registerAllSystemFonts();
        awaitFullDiscovery();
        return families.getOrDefault(key(family), List.of()).stream().map(face -> face.name).distinct()
                .toArray(String[]::new);
    }

    @Override
    public PGFont[] loadEmbeddedFont(String name, InputStream stream, float size, boolean register, boolean all) {
        return load(name, stream, null, size, register, all);
    }

    @Override
    public PGFont[] loadEmbeddedFont(String name, String path, float size, boolean register, boolean all) {
        try (InputStream stream = Files.newInputStream(Path.of(path))) {
            return load(name, stream, path, size, register, all);
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    private PGFont[] load(String name, InputStream stream, String path, float size, boolean register, boolean all) {
        try {
            byte[] bytes = stream.readNBytes(SFNT.LIMIT + 1);
            if (bytes.length > SFNT.LIMIT)
                return null;
            FontCollection fonts = FontCollection.parse(MemorySegment.ofArray(bytes));
            int count = all ? fonts.faceCount() : 1;
            // Even overlapping TTC directory offsets would otherwise instantiate one face per entry.
            if (count > 1024)
                return null;
            var files = new PureFontFile[count];
            var result = new PGFont[count];
            for (int i = 0; i < count; i++) {
                files[i] = new PureFontFile(fonts.face(i), path, fonts.faceCount(), true, register);
                result[i] = embeddedFont(files[i], size);
            }
            if (register)
                register(name, files);
            return result;
        } catch (IOException | RuntimeException invalid) {
            if (debugFonts)
                System.err.println("Cannot load embedded font: " + invalid);
            return null;
        }
    }

    private synchronized void register(String alias, PureFontFile[] files) {
        for (var font : files) {
            var face = new Face(font.getFamilyName(), font.getFullName(), font.face().style(), null,
                    font.face().faceIndex());
            face.resource = font;
            var old = embedded.put(key(face.name), font);
            if (old != null) {
                composites.remove(old);
                names.values().removeIf(f -> f.resource == old);
                families.values().forEach(list -> list.removeIf(f -> f.resource == old));
            }
            names.put(key(face.name), face);
            names.put(key(font.getPSName()), face);
            if (font == files[0] && alias != null)
                names.put(key(alias), face);
            var aliases = new LinkedHashSet<>(font.face().localizedFamilies());
            aliases.add(face.family);
            for (String family : aliases) {
                var list = families.computeIfAbsent(key(family), _ -> new ArrayList<>());
                if (!list.contains(face))
                    list.addFirst(face);
            }
        }
    }

    @Override
    public synchronized int test_getNumEmbeddedFonts() {
        return embedded.size();
    }
}
