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

package test.org.glavo.purefx.font;

import static org.glavo.purefx.internal.font.TableTag.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.purefx.internal.font.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Synthetic fonts cover directory metadata, release of file mappings and cache invalidation.
@NotNullByDefault
class FontDirectoryScannerAndCacheTest {
    /// High bits of unsigned big-endian fields must survive packing into Java longs.
    private static TestFontBuilder classified() {
        var font = new TestFontBuilder();
        ByteBuffer.wrap(font.table(OS2)).putInt(42, 0x80000001).putInt(46, 2)
                .putInt(50, 3).putInt(54, 0x80000004).putInt(78, 5).putInt(82, 6);
        return font;
    }

    /// Typographic family and subfamily are preferred while legacy names remain searchable.
    @Test
    void metadata() {
        var font = classified();
        var face = FontFace.parse(font.build());
        assertEquals(0x280000001L, face.unicodeRangeLo());
        assertEquals(0x8000000400000003L, face.unicodeRangeHi());
        assertEquals(0x600000005L, face.codePageRange());
        assertEquals("Family", face.familyName());
        assertEquals("Book", face.subfamilyName());
        assertEquals(List.of("Unicode", "Other", "Family", "Legacy"), face.localizedFamilies());
        assertEquals(-80, face.metrics().underlinePosition());
        assertEquals(50, face.metrics().underlineThickness());
        assertEquals(300, face.metrics().strikeoutPosition());
        assertEquals(40, face.metrics().strikeoutThickness());
        ByteBuffer.wrap(font.table(OS2)).putShort(0, (short) 0);
        assertEquals(0, FontFace.parse(font.build()).codePageRange());
        font.tables.remove(OS2.toASCII());
        font.tables.remove(POST.toASCII());
        var missing = FontFace.parse(font.build());
        assertEquals(0, missing.unicodeRangeLo());
        assertEquals(0, missing.unicodeRangeHi());
        assertTrue(missing.metrics().strikeoutThickness() > 0);
        assertTrue(missing.metrics().underlineThickness() > 0);
        assertTrue(missing.metrics().underlinePosition() < 0);
        assertTrue(missing.metrics().strikeoutPosition() > 0);
    }

    /// Directory entries alone suffice for flags, even with unusable outline and variation data.
    @Test
    void recursive(@TempDir Path root) throws IOException {
        var child = Files.createDirectories(root.resolve("a/b"));
        var font = classified().put(FVAR, new byte[1]).put(COLR, new byte[1]).put(CPAL, new byte[1])
                .put(SBIX, new byte[1]).put(CMAP, new byte[1]);
        var color = classified().put(CBDT, new byte[1]).put(CBLC, new byte[1]);
        var collection = TestFontBuilder.collection(false, font, color).toArray(JAVA_BYTE);
        Files.write(root.resolve("regular.tTF"), classified().build().toArray(JAVA_BYTE));
        Files.write(child.resolve("family.OTc"), collection);
        Files.write(child.resolve("other.TTC"), collection);
        Files.write(child.resolve("single.otF"), font.build().toArray(JAVA_BYTE));
        Files.write(child.resolve("ignored.txt"), collection);
        var deep = Files.createDirectories(root.resolve("1/2/3/4/5/6"));
        Files.write(deep.resolve("deep.ttf"), collection);
        assertEquals(1, FontDirectoryScanner.scan(1, root).size());
        assertEquals(6, FontDirectoryScanner.scan(root, child).size());
        assertEquals(8, FontDirectoryScanner.scan(7, root).size());
        var entries = FontDirectoryScanner.scan(child);
        var first = entries.getFirst();
        assertTrue(first.variable());
        assertTrue(first.colorOutlines());
        assertTrue(first.colorBitmaps());
        assertTrue(entries.get(1).colorBitmaps());
        assertFalse(entries.get(1).variable());
        assertEquals(1, entries.get(1).faceIndex());
        assertEquals(0x280000001L, first.unicodeRangeLo());
        assertEquals(0x8000000400000003L, first.unicodeRangeHi());
        assertEquals(0x600000005L, first.codePageRange());
        assertTrue(first.localizedFamilies().contains("Legacy"));
        var cache = new FontIndexCache(root.resolve("cache/index"));
        assertEquals(entries, cache.scan(child));
        assertEquals(entries, cache.scan(child));
        assertEquals(entries, new FontIndexCache(null).scan(child));
    }

    /// Preserving the source stamp tests a true cache hit. Either size or mtime invalidates it.
    @Test
    void incremental(@TempDir Path root) throws IOException {
        var path = root.resolve("font.ttf");
        var index = root.resolve("index");
        var cache = new FontIndexCache(index);
        var source = classified();
        Files.write(path, source.build().toArray(JAVA_BYTE));
        var modified = Files.getLastModifiedTime(path);
        var cold = cache.scan(root);
        assertEquals(1, cold.size());
        Files.setLastModifiedTime(index, FileTime.fromMillis(10000));
        var stamp = Files.getLastModifiedTime(index);
        ByteBuffer.wrap(source.table(OS2)).putShort(4, (short) 700);
        Files.write(path, source.build().toArray(JAVA_BYTE));
        Files.setLastModifiedTime(path, modified);
        assertEquals(cold, new FontIndexCache(index).scan(root));
        assertEquals(stamp, Files.getLastModifiedTime(index));
        Files.setLastModifiedTime(path, FileTime.fromMillis(modified.toMillis() + 10000));
        assertEquals(700, cache.scan(root).getFirst().style().weightClass());
        var secondStamp = Files.getLastModifiedTime(path);
        Files.write(path, new byte[1]);
        Files.setLastModifiedTime(path, secondStamp);
        assertTrue(cache.scan(root).isEmpty());
        Files.delete(path);
        var other = root.resolve("other.otf");
        Files.write(other, source.build().toArray(JAVA_BYTE));
        assertEquals(1, cache.scan(root).size());
        Files.delete(other);
        assertTrue(cache.scan(root).isEmpty());
        assertEquals(0, ByteBuffer.wrap(Files.readAllBytes(index)).getInt(8));
    }

    /// Truncation, unknown versions and corrupted entries all lead to a fresh, valid index.
    @Test
    void recovery(@TempDir Path root) throws IOException {
        Files.write(root.resolve("a.ttf"), classified().build().toArray(JAVA_BYTE));
        var file = root.resolve("index");
        var cache = new FontIndexCache(file);
        var expected = cache.scan(root);
        var good = Files.readAllBytes(file);
        for (int offset : new int[] { 0, 7, good.length - 6 }) {
            var damaged = good.clone();
            damaged[offset] ^= 1;
            Files.write(file, damaged);
            assertEquals(expected, cache.scan(root));
            assertArrayEquals(good, Files.readAllBytes(file));
        }
        Files.write(file, new byte[1]);
        assertEquals(expected, cache.scan(root));
        assertArrayEquals(good, Files.readAllBytes(file));
    }

    /// Relative and overlapping roots canonicalize once and deduplicate consistently.
    @Test
    void canonicalAndOverlappingRoots(@TempDir Path root) throws IOException {
        var child = Files.createDirectories(root.resolve("a/b"));
        Files.write(root.resolve("root.ttf"), classified().build().toArray(JAVA_BYTE));
        Files.write(child.resolve("nested.ttf"), classified().build().toArray(JAVA_BYTE));
        var viaParent = child.resolve("../..");
        var direct = FontDirectoryScanner.scan(root);
        var overlapped = FontDirectoryScanner.scan(viaParent, child);
        assertEquals(direct, overlapped);
        for (var entry : overlapped) {
            assertTrue(entry.filePath().isAbsolute());
            assertEquals(entry.filePath().toRealPath(), entry.filePath());
        }
    }

    /// Symbolic links inside scanned directories are never followed.
    @Test
    void skipsSymbolicLinks(@TempDir Path root) throws IOException {
        var realDir = Files.createDirectories(root.resolve("real"));
        var target = Files.write(root.resolve("target.ttf"), classified().build().toArray(JAVA_BYTE));
        var link = realDir.resolve("link.ttf");
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException unavailable) {
            Assumptions.assumeTrue(false, "Symbolic links are unavailable in this environment");
        }
        Files.write(realDir.resolve("regular.ttf"), classified().build().toArray(JAVA_BYTE));
        var entries = FontDirectoryScanner.scan(realDir);
        assertEquals(1, entries.size());
        assertEquals(realDir.resolve("regular.ttf").toRealPath(), entries.getFirst().filePath());
    }

    /// Parallel cold reads match sequential ordering and subsequent scans hit the persistent cache.
    @Test
    void parallelColdReadMatchesOrderAndCaches(@TempDir Path root) throws IOException {
        var dir = Files.createDirectories(root.resolve("fonts"));
        for (int i = 0; i < 24; i++) {
            var font = classified();
            ByteBuffer.wrap(font.table(OS2)).putShort(4, (short) (100 + i * 25));
            Files.write(dir.resolve(String.format("font-%02d.ttf", i)), font.build().toArray(JAVA_BYTE));
        }
        var index = root.resolve("cache/index.bin");
        var cache = new FontIndexCache(index);
        var cold = cache.scan(dir);
        assertEquals(24, cold.size());
        for (int i = 0; i < 24; i++) {
            assertEquals(String.format("font-%02d.ttf", i), cold.get(i).filePath().getFileName().toString());
            assertEquals(100 + i * 25, cold.get(i).style().weightClass());
        }
        var stamp = Files.getLastModifiedTime(index);
        var warm = cache.scan(dir);
        assertEquals(cold, warm);
        assertEquals(stamp, Files.getLastModifiedTime(index));
        assertEquals(cold, new FontIndexCache(null).scan(dir));
        assertEquals(cold, FontIndexCache.readFiles(cold.stream().map(FontDirectoryScanner.Entry::filePath).toList()));
    }

    /// System properties control whether the default font index cache is enabled and where it lives.
    @Test
    void systemDefaultProperties(@TempDir Path root) throws IOException {
        var dir = Files.createDirectories(root.resolve("fonts"));
        Files.write(dir.resolve("sample.ttf"), classified().build().toArray(JAVA_BYTE));
        var tempCache = root.resolve("custom/font-index.bin");
        var prevEnabled = System.getProperty("purefx.font.indexCache");
        var prevFile = System.getProperty("purefx.font.indexCacheFile");
        var prevJavafxCache = System.getProperty("javafx.cachedir");
        try {
            System.setProperty("purefx.font.indexCache", "false");
            System.setProperty("purefx.font.indexCacheFile", tempCache.toString());
            var disabled = FontIndexCache.systemDefault();
            assertFalse(disabled.isEnabled());
            assertFalse(disabled.hasReadableCache());
            assertEquals(1, disabled.scan(dir).size());
            assertFalse(Files.exists(tempCache));

            System.setProperty("purefx.font.indexCache", "true");
            var configured = FontIndexCache.systemDefault();
            assertTrue(configured.isEnabled());
            assertFalse(configured.hasReadableCache());
            assertEquals(1, configured.scan(dir).size());
            assertTrue(configured.hasReadableCache());

            var jfxCache = root.resolve("jfx-cache");
            System.clearProperty("purefx.font.indexCacheFile");
            System.setProperty("javafx.cachedir", jfxCache.toString());
            var fallback = FontIndexCache.systemDefault();
            assertTrue(fallback.isEnabled());
            assertFalse(fallback.hasReadableCache());
            assertEquals(1, fallback.scan(dir).size());
            assertTrue(Files.exists(jfxCache.resolve("purefx").resolve("font").resolve("font-index.bin")));
        } finally {
            restoreProperty("purefx.font.indexCache", prevEnabled);
            restoreProperty("purefx.font.indexCacheFile", prevFile);
            restoreProperty("javafx.cachedir", prevJavafxCache);
        }
    }

    /// Restores or clears a system property changed by a test.
    private static void restoreProperty(String key, @org.jetbrains.annotations.Nullable String value) {
        if (value == null)
            System.clearProperty(key);
        else
            System.setProperty(key, value);
    }
}
