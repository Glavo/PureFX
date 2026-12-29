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
import org.glavo.purefx.internal.font.FontDirectoryScanner.Entry;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.FontStyle;
import org.glavo.purefx.internal.font.internal.SFNT;

import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

public final class PureFontFactory extends PrismFontFactory {
    private record FaceKey(String pathKey, int index) {}

    private final Map<String, List<Face>> families = new LinkedHashMap<>();
    private final Map<String, Face> names = new HashMap<>();
    private final Map<String, List<Face>> byFile = new HashMap<>();
    private final Map<FaceKey, Face> byKey = new HashMap<>();
    private final Map<FaceKey, PureFontFile> opened = new HashMap<>();
    private final Map<String, FontCollection> collections = new HashMap<>();
    private final Map<PureFontFile, FontResource> composites = new IdentityHashMap<>();
    private final Map<String, PureFontFile> embedded = new LinkedHashMap<>();
    private final List<String> discoveredFamilies = new ArrayList<>();
    private PureSystemFontDiscovery system;
    private boolean unmappedResolved;
    private PureFontFile missing;

    public PureFontFactory() {}

    /// Isolated directory set for applications without a system font service.
    public PureFontFactory(List<Path> directories) {
        index(new PureSystemFontDiscovery(FontDirectoryScanner.scan(directories.toArray(Path[]::new)), Map.of()));
    }

    /// Package-private constructor for testing synthetic discovery snapshots.
    PureFontFactory(PureSystemFontDiscovery discovery) {
        index(discovery);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static String fileKey(Path path) {
        String normalized = path.toAbsolutePath().normalize().toString();
        return PureSystemFontDiscovery.isWindows() ? normalized.toLowerCase(Locale.ROOT) : normalized;
    }

    private static String fileKey(String path) {
        try {
            return fileKey(Path.of(path));
        } catch (InvalidPathException ignored) {
            return PureSystemFontDiscovery.isWindows() ? path.toLowerCase(Locale.ROOT) : path;
        }
    }

    private static boolean excluded(String name, boolean excludeDotNames) {
        return excludeDotNames && (name.startsWith(".") || name.startsWith("System Font"));
    }

    public String getSystemFontDir() {
        return PureSystemFontDiscovery.systemDirectory().toString();
    }

    @Override
    protected synchronized void registerAllSystemFonts() {
        if (system == null)
            index(PureSystemFontDiscovery.discover());
    }

    private void index(PureSystemFontDiscovery discovery) {
        var familyOrder = new LinkedHashSet<String>();
        for (var entry : discovery.faces()) {
            familyOrder.add(entry.familyName());
        }
        discoveredFamilies.addAll(familyOrder);
        indexEntries(discovery.faces());
        system = new PureSystemFontDiscovery(List.of(), discovery.aliases(), discovery.osFallbacks(),
                discovery.unmappedFiles(), discovery.excludeDotNames());
    }

    private void indexEntries(List<Entry> entries) {
        for (var entry : entries)
            indexEntry(entry);
    }

    private Face indexEntry(Entry entry) {
        String pathKey = fileKey(entry.filePath());
        Face face = null;
        if (entry.faceIndex() >= 0) {
            var faceKey = new FaceKey(pathKey, entry.faceIndex());
            face = byKey.get(faceKey);
            if (face == null) {
                face = new Face(entry.familyName(), entry.fullName(), entry.style(), entry.filePath(),
                        entry.faceIndex());
                byKey.put(faceKey, face);
                byFile.computeIfAbsent(pathKey, _ -> new ArrayList<>()).add(face);
            }
        } else {
            face = new Face(entry.familyName(), entry.fullName(), entry.style(), entry.filePath(), -1);
            byFile.computeIfAbsent(pathKey, _ -> new ArrayList<>()).add(face);
        }
        names.putIfAbsent(key(entry.fullName()), face);
        names.putIfAbsent(key(entry.postScriptName()), face);
        addFamily(entry.familyName(), face);
        for (String alias : entry.localizedFamilies())
            addFamily(alias, face);
        return face;
    }

    private void addFamily(String family, Face face) {
        var list = families.computeIfAbsent(key(family), _ -> new ArrayList<>());
        if (!list.contains(face))
            list.add(face);
    }

    private synchronized void resolveUnmappedFiles() {
        if (unmappedResolved || system == null || system.unmappedFiles().isEmpty())
            return;
        unmappedResolved = true;
        for (Path path : system.unmappedFiles()) {
            var entries = FontDirectoryScanner.read(path);
            if (entries != null)
                indexEntries(entries);
        }
        system = new PureSystemFontDiscovery(List.of(), system.aliases(), system.osFallbacks(),
                List.of(), system.excludeDotNames());
    }

    private FontCollection openCollection(Path path) throws IOException {
        String pathKey = fileKey(path);
        FontCollection collection = collections.get(pathKey);
        if (collection == null) {
            try (var channel = FileChannel.open(path)) {
                long length = channel.size();
                if (length <= 0 || length > SFNT.LIMIT)
                    throw new IOException("Invalid font size");
                var data = channel.map(FileChannel.MapMode.READ_ONLY, 0, length, Arena.ofAuto());
                collection = FontCollection.parse(data);
                collections.put(pathKey, collection);
            }
        }
        return collection;
    }

    private void resolveCollectionIndices(Path path, FontCollection collection) {
        String pathKey = fileKey(path);
        List<Entry> entries = FontDirectoryScanner.read(collection, path);
        if (entries.isEmpty())
            return;
        List<Face> pending = byFile.getOrDefault(pathKey, List.of());
        for (Face face : pending) {
            if (face.index >= 0)
                continue;
            Entry match = matchEntry(face, entries);
            face.index = match != null ? match.faceIndex() : 0;
            byKey.putIfAbsent(new FaceKey(pathKey, face.index), face);
        }
        indexEntries(entries);
    }

    private static Entry matchEntry(Face target, List<Entry> entries) {
        String targetName = target.name;
        String targetFamily = target.family;
        for (Entry entry : entries) {
            if (entry.fullName().equalsIgnoreCase(targetName)
                    || entry.postScriptName().equalsIgnoreCase(targetName))
                return entry;
        }
        boolean bold = target.style.weightClass() >= 700;
        boolean italic = target.style.italic() || target.style.oblique();
        Entry bestFamily = null;
        int bestFamilyDist = Integer.MAX_VALUE;
        for (Entry entry : entries) {
            boolean familyMatch = entry.familyName().equalsIgnoreCase(targetFamily);
            if (!familyMatch) {
                for (String alias : entry.localizedFamilies()) {
                    if (alias.equalsIgnoreCase(targetFamily)) {
                        familyMatch = true;
                        break;
                    }
                }
            }
            if (familyMatch) {
                int dist = styleDistance(entry.style(), bold, italic);
                if (dist < bestFamilyDist) {
                    bestFamilyDist = dist;
                    bestFamily = entry;
                }
            }
        }
        if (bestFamily != null)
            return bestFamily;
        Entry best = null;
        int bestDist = Integer.MAX_VALUE;
        for (Entry entry : entries) {
            int dist = styleDistance(entry.style(), bold, italic);
            if (dist < bestDist) {
                bestDist = dist;
                best = entry;
            }
        }
        return best;
    }

    private static int styleDistance(FontStyle style, boolean bold, boolean italic) {
        int slant = (style.italic() || style.oblique()) == italic ? 0 : 1000;
        return slant + Math.abs(style.weightClass() - (bold ? 700 : 400)) + 100 * Math.abs(style.widthClass() - 5);
    }

    private final class Face {
        final String family;
        final String name;
        final FontStyle style;
        final Path path;
        int index;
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
            return styleDistance(style, bold, italic);
        }

        PureFontFile open() {
            if (resource == null && !failed) {
                try {
                    String pathKey = fileKey(path);
                    if (index < 0) {
                        FontCollection collection = openCollection(path);
                        resolveCollectionIndices(path, collection);
                        if (index < 0)
                            index = 0;
                    }
                    var faceKey = new FaceKey(pathKey, index);
                    PureFontFile shared = opened.get(faceKey);
                    if (shared != null) {
                        resource = shared;
                    } else {
                        resource = createFontFile(name, path.toString(), index, true, false, false);
                        opened.put(faceKey, resource);
                    }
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
        FontCollection collection = openCollection(Path.of(filename));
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
        String alias = switch (key(family)) {
            case "system" -> "system";
            case "sansserif", "sans-serif", "default", "dialog" -> "sans-serif";
            case "monospaced", "monospace", "dialoginput" -> "monospace";
            case "serif" -> "serif";
            default -> null;
        };
        if (alias == null) {
            var font = physical(family, bold, italic);
            if (font == null && !unmappedResolved && !system.unmappedFiles().isEmpty()) {
                resolveUnmappedFiles();
                font = physical(family, bold, italic);
            }
            return wrap(font, composite);
        }
        for (String candidate : system.candidates(alias)) {
            var font = physical(candidate, bold, italic);
            if (font != null)
                return wrap(font, composite);
        }
        if (!unmappedResolved && !system.unmappedFiles().isEmpty()) {
            resolveUnmappedFiles();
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
        if (file != null) {
            String pathKey = fileKey(file);
            var matched = findByFile(pathKey, name);
            if (matched != null) {
                var font = matched.open();
                // A linked file can disappear after discovery. Composite slots must remain usable.
                return font == null ? getDefaultFontResource(composite) : wrap(font, composite);
            }
            if (!byFile.containsKey(pathKey)) {
                Path path = safePath(file);
                if (path != null && Files.isRegularFile(path)) {
                    try {
                        FontCollection collection = openCollection(path);
                        indexEntries(FontDirectoryScanner.read(collection, path));
                        matched = findByFile(pathKey, name);
                        if (matched == null) {
                            var list = byFile.get(pathKey);
                            if (list != null && !list.isEmpty())
                                matched = list.getFirst();
                        }
                        if (matched != null) {
                            var font = matched.open();
                            return font == null ? getDefaultFontResource(composite) : wrap(font, composite);
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // Fall through to unmapped resolution or null.
                    }
                }
            }
            if (matched == null && byFile.containsKey(pathKey)) {
                Path path = safePath(file);
                if (name == null || (path != null && path.getFileName() != null
                        && path.getFileName().toString().equalsIgnoreCase(name))) {
                    var list = byFile.get(pathKey);
                    if (list != null && !list.isEmpty()) {
                        var font = list.getFirst().open();
                        return font == null ? getDefaultFontResource(composite) : wrap(font, composite);
                    }
                }
            }
            if (!unmappedResolved && !system.unmappedFiles().isEmpty()) {
                resolveUnmappedFiles();
                matched = findByFile(pathKey, name);
                if (matched != null) {
                    var font = matched.open();
                    return font == null ? getDefaultFontResource(composite) : wrap(font, composite);
                }
            }
            return null;
        }
        Face face = name == null ? null : names.get(key(name));
        if (face != null)
            return wrap(face.open(), composite);
        boolean couldResolve = !unmappedResolved && !system.unmappedFiles().isEmpty();
        var byFamily = getFontResource(name, false, false, composite);
        if (byFamily != null)
            return byFamily;
        if (couldResolve && name != null) {
            resolveUnmappedFiles();
            face = names.get(key(name));
            if (face != null)
                return wrap(face.open(), composite);
        }
        return null;
    }

    private Face findByFile(String pathKey, String name) {
        var faces = byFile.get(pathKey);
        if (faces == null)
            return null;
        for (Face face : faces) {
            if (name == null || name.equalsIgnoreCase(face.name) || name.equalsIgnoreCase(face.family))
                return face;
        }
        return null;
    }

    private static Path safePath(String file) {
        try {
            return Path.of(file);
        } catch (InvalidPathException ignored) {
            return null;
        }
    }

    @Override
    public GlyphLayout createGlyphLayout() {
        return new PureGlyphLayout();
    }

    @Override
    public synchronized FontFallbackInfo getFallbacks(FontResource primary) {
        registerAllSystemFonts();
        var result = new FontFallbackInfo();
        var seenFiles = new HashSet<String>();
        String primaryName = primary == null ? null : primary.getFullName();
        String primaryFile = primary == null || primary.getFileName() == null ? null : fileKey(primary.getFileName());
        int count = 0;

        // Prism encodes the slot in the high byte and reserves space for dynamically added faces.
        for (var fb : system.osFallbacks()) {
            String pathStr = fb.path().toString();
            String pathKey = fileKey(fb.path());
            String name = fb.name();
            FontResource resource = null;
            if (name == null) {
                var indexed = byFile.get(pathKey);
                if (indexed != null && !indexed.isEmpty()) {
                    Face picked = indexed.getFirst();
                    if (primary != null) {
                        int bestDist = picked.distance(primary.isBold(), primary.isItalic());
                        for (Face candidate : indexed) {
                            int dist = candidate.distance(primary.isBold(), primary.isItalic());
                            if (dist < bestDist) {
                                bestDist = dist;
                                picked = candidate;
                            }
                        }
                    }
                    name = picked.name;
                    resource = picked.resource;
                } else {
                    name = fb.path().getFileName().toString();
                }
            }
            if (primaryName != null && name.equalsIgnoreCase(primaryName))
                continue;
            if (fb.name() == null && primaryFile != null && pathKey.equals(primaryFile))
                continue;
            if (result.containsName(name) || (fb.name() == null && !seenFiles.add(pathKey)))
                continue;
            result.add(name, pathStr, resource);
            seenFiles.add(pathKey);
            if (++count == 125)
                return result;
        }

        var order = new LinkedHashSet<>(PureSystemFontDiscovery.FALLBACKS);
        for (var font : embedded.values())
            order.add(font.getFamilyName());
        order.addAll(discoveredFamilies);
        for (String family : order) {
            Face face = best(family, primary != null && primary.isBold(), primary != null && primary.isItalic());
            if (face == null || result.containsName(face.name))
                continue;
            if (primaryName != null && face.name.equalsIgnoreCase(primaryName))
                continue;
            result.add(face.name, face.path == null ? null : face.path.toString(), face.resource);
            if (++count == 125)
                break;
        }
        return result;
    }

    private String[] list(boolean family) {
        registerAllSystemFonts();
        resolveUnmappedFiles();
        boolean exclude = system.excludeDotNames();
        var result = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        result.addAll(logicalNames(family));
        for (var list : families.values()) {
            for (Face face : list) {
                String value = family ? face.family : face.name;
                if (!excluded(value, exclude))
                    result.add(value);
            }
        }
        for (var font : embedded.values()) {
            String value = family ? font.getFamilyName() : font.getFullName();
            if (!excluded(value, exclude))
                result.add(value);
        }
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
        resolveUnmappedFiles();
        boolean exclude = system.excludeDotNames();
        return families.getOrDefault(key(family), List.of()).stream()
                .map(face -> face.name)
                .filter(name -> !excluded(name, exclude))
                .distinct()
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
