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

package org.glavo.purefx.internal.font;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.purefx.internal.font.TableTag.*;

/// Scans font trees without following symbolic links, retaining mappings or loading outlines.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontDirectoryScanner {
    /// Maximum distance from each root, counting the font file itself.
    public static final int DEFAULT_MAX_DEPTH = 6;

    /// No instances.
    private FontDirectoryScanner() {}

    /// Detached metadata for one face in a file.
    @NotNullByDefault
    public record Entry(String familyName, FontStyle style, Path filePath, int faceIndex,
            long unicodeRangeLo, long unicodeRangeHi, long codePageRange,
            boolean variable, boolean colorOutlines, boolean colorBitmaps,
            @Unmodifiable List<String> localizedFamilies, String fullName, String postScriptName) {
        /// Takes an immutable snapshot of the family aliases.
        public Entry {
            localizedFamilies = List.copyOf(localizedFamilies);
        }

        /// A face with no additional coverage or format hints.
        public Entry(String familyName, FontStyle style, Path filePath, int faceIndex) {
            this(familyName, style, filePath, faceIndex, 0, 0, 0, false, false, false, List.of(), familyName,
                    familyName);
        }
    }

    /// Ignores inaccessible files, unsupported fonts and missing directories.
    public static @Unmodifiable List<Entry> scan(Path... directories) {
        return scan(DEFAULT_MAX_DEPTH, directories);
    }

    /// A depth of one scans only immediate children of each directory.
    public static @Unmodifiable List<Entry> scan(int maxDepth, Path... directories) {
        return new FontIndexCache(null).scan(maxDepth, directories);
    }

    /// Preserves root priority and deterministic ordering across overlapping trees.
    static Map<Path, BasicFileAttributes> files(int maxDepth, Path... directories) {
        if (maxDepth < 0)
            throw new IllegalArgumentException("Negative scan depth");
        var result = new LinkedHashMap<Path, BasicFileAttributes>();
        for (Path dir : directories) {
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS))
                continue;
            Path root;
            try {
                root = dir.toRealPath();
            } catch (IOException ignored) {
                continue;
            }
            var files = new TreeMap<Path, BasicFileAttributes>();
            try {
                Files.walkFileTree(root, Set.of(), maxDepth, new SimpleFileVisitor<>() {
                    /// Skips symbolic link and junction subdirectories without leaving the root.
                    @Override
                    public FileVisitResult preVisitDirectory(Path dirPath, BasicFileAttributes attrs) {
                        if (!dirPath.equals(root) && (attrs.isSymbolicLink() || attrs.isOther()))
                            return FileVisitResult.SKIP_SUBTREE;
                        return FileVisitResult.CONTINUE;
                    }

                    /// Indexes regular font files under the canonicalized root path.
                    @Override
                    public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) {
                        if (!attrs.isRegularFile() || attrs.isSymbolicLink())
                            return FileVisitResult.CONTINUE;
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (name.endsWith(".ttf") || name.endsWith(".otf") ||
                                name.endsWith(".woff") || name.endsWith(".woff2") ||
                                name.endsWith(".ttc") || name.endsWith(".otc") || name.endsWith(".dfont")) {
                            files.put(path, attrs);
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    /// Skips inaccessible files or subtrees.
                    @Override
                    public FileVisitResult visitFileFailed(Path path, IOException failure) {
                        return FileVisitResult.CONTINUE;
                    }

                    /// Keeps sibling directories eligible after a partial read.
                    @Override
                    public FileVisitResult postVisitDirectory(Path path, @Nullable IOException failure) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {
                // Other directories may still be accessible.
            }
            result.putAll(files);
        }
        return result;
    }

    /// Releases the mapping before moving to the next file. Transient failures are never cached.
    public static @Nullable @Unmodifiable List<Entry> read(Path path) {
        try (var file = FileChannel.open(path); var arena = Arena.ofConfined()) {
            var data = file.map(FileChannel.MapMode.READ_ONLY, 0, file.size(), arena);
            return read(FontCollection.parse(data), path);
        } catch (IOException ignored) {
            return null;
        } catch (FontException ignored) {
            // An unsupported container has no usable faces.
            return List.of();
        }
    }

    /// Reads detached metadata for every usable face in an already-parsed collection.
    public static @Unmodifiable List<Entry> read(FontCollection fonts, Path path) {
        var result = new ArrayList<Entry>();
        for (int i = 0; i < fonts.faceCount(); i++) {
            try {
                MemorySegment data = fonts.data(i);
                long directory = fonts.directory(i);
                @Nullable
                MemorySegment names = FontFace.table(data, directory, NAME);
                @Nullable
                String family = FontFace.familyName(names);
                if (family == null || family.isBlank())
                    continue;
                @Nullable
                MemorySegment head = FontFace.table(data, directory, HEAD);
                if (head == null)
                    continue;
                int mac = org.glavo.purefx.internal.font.internal.Bytes.u16(head, 44);
                @Nullable
                MemorySegment os = FontFace.table(data, directory, OS2);
                var style = FontFace.style(mac, os, FontFace.table(data, directory, POST));
                result.add(new Entry(family, style, path, i, FontFace.rangePair(os, 42),
                        FontFace.rangePair(os, 50), FontFace.codePageRange(os),
                        FontFace.table(data, directory, FVAR) != null,
                        FontFace.table(data, directory, SVG) != null
                                || FontFace.table(data, directory, COLR) != null
                                        && FontFace.table(data, directory, CPAL) != null,
                        FontFace.table(data, directory, SBIX) != null ||
                                FontFace.table(data, directory, CBDT) != null
                                        && FontFace.table(data, directory, CBLC) != null,
                        FontFace.localizedFamilies(names),
                        Objects.requireNonNullElse(FontFace.name(names, 4), family),
                        Objects.requireNonNullElse(FontFace.name(names, 6), family)));
            } catch (FontException ignored) {
                // One damaged face need not exclude its siblings.
            }
        }
        return List.copyOf(result);
    }
}
