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

import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.PrismFontFactory;
import org.glavo.purefx.internal.glass.macos.internal.MacOSFontDiscovery;
import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.font.FontCollection;
import org.glavo.purefx.internal.font.FontDirectoryScanner;
import org.glavo.purefx.internal.font.FontException;
import org.glavo.purefx.internal.font.FontStyle;
import org.glavo.purefx.internal.font.fx.PureFontFactory;
import org.glavo.purefx.internal.font.fx.PureFontFactoryShim;
import org.glavo.purefx.internal.font.fx.PureFontFile;
import org.glavo.purefx.internal.glass.win32.internal.Win32Appearance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static test.org.glavo.purefx.font.WebFontDecoderTest.*;

class PureFontFactoryTest {
    private final PureFontFactory factory = new PureFontFactory(List.of());

    @Test
    void lcdContrastUsesPlatformSettings() {
        float expected = PrismFontFactory.isWindows ? Win32Appearance.lcdContrast() : 1.3f;
        assertTrue(expected > 0 && Float.isFinite(expected));
        assertEquals(expected, PrismFontFactory.getLCDContrast());
    }

    @Test
    void systemFontSizeUsesDesktopMetrics() {
        assumeTrue(System.getProperty("com.sun.javafx.fontSize") == null);
        float expected = PrismFontFactory.isWindows ? Win32Appearance.messageFontSize()
                : PrismFontFactory.isMacOSX ? MacOSFontDiscovery.systemFontSize() : 13f;
        assertTrue(expected > 0 && Float.isFinite(expected));
        assertEquals(expected, PrismFontFactory.getSystemFontSize());
    }

    @Test
    void embeddedContainers(@TempDir Path directory) throws IOException {
        var ttf = new TestFontBuilder();
        var otf = compact();
        for (byte[] bytes : List.of(ttf.build().toArray(JAVA_BYTE), otf.build().toArray(JAVA_BYTE),
                packWOFF1(ttf), fixture("slice.woff2"), fixture("stored.woff2"))) {
            var font = factory.loadEmbeddedFont(null, new ByteArrayInputStream(bytes), 20, false, true);
            assertNotNull(font);
            assertEquals(1, font.length);
            assertTrue(font[0].getFontResource().getFileName().startsWith("memory:"));
            assertEquals(20, font[0].getSize());
            var file = Files.write(directory.resolve("font"), bytes);
            var pathFont = factory.loadEmbeddedFont(null, file.toString(), 20, false, true);
            assertEquals(font[0].getFullName(), pathFont[0].getFullName());
            Files.delete(file);
        }
        for (byte[] bytes : List.of(TestFontBuilder.collection(false, ttf, ttf).toArray(JAVA_BYTE),
                TestFontBuilder.collection(true, otf, otf).toArray(JAVA_BYTE), fixture("collection.woff2"))) {
            var fonts = factory.loadEmbeddedFont(null, new ByteArrayInputStream(bytes), 20, false, true);
            assertNotNull(fonts);
            assertEquals(2, fonts.length);
            assertEquals(1, ((PureFontFile) fonts[1].getFontResource()).face().faceIndex());
            assertEquals(1, factory.loadEmbeddedFont(null, new ByteArrayInputStream(bytes), 20, false, false).length);
        }
        assertEquals(0, factory.test_getNumEmbeddedFonts());
    }

    @Test
    void registerAfterEmptyScan() {
        for (String family : List.of("System", "SansSerif", "Serif", "Monospaced", "Dialog", "DialogInput")) {
            var empty = (PureFontFile) factory.getFontResource(family, false, false, false);
            assertEquals(0, empty.getGlyphMapper().getGlyphCode('A'));
            assertEquals(0, empty.getAdvance(0, 20));
            assertEquals(20, empty.getFontMetrics(20).getLineHeight());
            assertEquals(0, factory.getFallbacks(empty).getFonts().length);
        }
        assertNull(factory.loadEmbeddedFont(null, new ByteArrayInputStream(new byte[128]), 0, true, true));
        assertEquals(0, factory.test_getNumEmbeddedFonts());
        var data = new TestFontBuilder().build().toArray(JAVA_BYTE);
        var font = factory.loadEmbeddedFont("Alias", new ByteArrayInputStream(data), 20, true, false)[0];
        FontResource file = font.getFontResource();
        assertEquals(1, factory.test_getNumEmbeddedFonts());
        assertSame(file, factory.getFontResource("System", false, false, false));
        assertSame(file, factory.getFontResource("legacy", false, false, false));
        assertSame(file, factory.getFontResource("alias", null, false));
        assertSame(file, factory.getFontResource("Family-Regular", null, false));
        assertTrue(List.of(factory.getFontFamilyNames()).contains("Family"));
        assertArrayEquals(new String[] { "Full Name" }, factory.getFontFullNames("Family"));
        var physical = (PureFontFile) file;
        assertTrue(physical.getNumHMetrics() > 0);
        assertEquals(0, physical.getIndexToLocFormat());
        var metrics = physical.getFontMetrics(20);
        assertEquals(-16, metrics.getAscent());
        assertEquals(4, metrics.getDescent());
        assertEquals(9.6, metrics.getXHeight(), 0.001);
        assertEquals(13.6, metrics.getCapHeight(), 0.001);
        assertEquals(-6, metrics.getStrikethroughOffset());
        assertEquals(0.8, metrics.getStrikethroughThickness(), 0.001);
        assertEquals(1.6, metrics.getUnderLineOffset(), 0.001);
        assertEquals(1, metrics.getUnderLineThickness());
    }

    @Test
    void resourceFork(@TempDir Path directory) throws IOException {
        byte[] ttf = new TestFontBuilder().build().toArray(JAVA_BYTE);
        byte[] otf = compact().build().toArray(JAVA_BYTE);
        int map = 256 + ttf.length + otf.length + 8;
        var file = ByteBuffer.allocate(map + 62);
        file.putInt(256).putInt(map).putInt(map - 256).putInt(62);
        file.position(256).putInt(ttf.length).put(ttf).putInt(otf.length).put(otf);
        file.position(map + 24).putShort((short) 28).putShort((short) 62);
        file.putShort((short) 0).putInt(0x73666e74).putShort((short) 1).putShort((short) 10);
        file.putInt(map + 38 + 12 + 4, 4 + ttf.length);
        Path path = Files.write(directory.resolve("fork.dfont"), file.array());
        assertEquals(2, FontDirectoryScanner.scan(directory).size());
        var fonts = factory.loadEmbeddedFont(null, path.toString(), 20, false, true);
        assertEquals(2, fonts.length);
        assertTrue(((PureFontFile) fonts[0].getFontResource()).face().hasTrueTypeOutlines());
        assertTrue(((PureFontFile) fonts[1].getFontResource()).face().hasCFFOutlines());
        file.putInt(map + 42, 0xffffff);
        assertThrows(FontException.class, () -> FontCollection.parse(MemorySegment.ofArray(file.array())));
    }

    @Test
    void linkedFontCanDisappearAfterDiscovery(@TempDir Path directory) throws IOException {
        Path file = Files.write(directory.resolve("linked.ttf"), new TestFontBuilder().build().toArray(JAVA_BYTE));
        var isolated = new PureFontFactory(List.of(directory));
        var linked = isolated.getFallbacks(null);
        assertArrayEquals(new String[] { "Full Name" }, linked.getFontNames());
        assertNull(linked.getFonts()[0]);
        Files.delete(file);
        var missing = isolated.getFontResource(linked.getFontNames()[0], linked.getFontFiles()[0], false);
        assertEquals(0, missing.getAdvance(0, 20));
        assertEquals(0, isolated.getFallbacks(null).getFonts().length);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void systemUsesWindowsMessageFont() {
        assumeTrue(WindowsABI.isSupported());
        var family = Win32Appearance.messageFontFamily();
        assertNotNull(family);
        var system = new PureFontFactory();
        for (boolean bold : new boolean[] { false, true }) {
            var expected = system.getFontResource(family, bold, false, false);
            assertNotNull(expected, family);
            assertSame(expected, system.getFontResource("System", bold, false, false));
        }
        assertNotNull(system.getFontResource("Segoe UI", false, false, false));
        var names = List.of(system.getFontFamilyNames());
        if (names.stream().anyMatch(n -> n.equals("Microsoft YaHei") || n.equals("微软雅黑")))
            assertNotNull(system.getFontResource("微软雅黑", false, false, false));
        if (names.stream().anyMatch(n -> n.equals("SimSun") || n.equals("宋体")))
            assertNotNull(system.getFontResource("宋体", false, false, false));
    }

    @Test
    void lazyTtcIndexAndDeferredUnmappedResolution(@TempDir Path tempDir) throws IOException {
        var face0 = new TestFontBuilder();
        var face1 = new TestFontBuilder();
        ByteBuffer.wrap(face1.table(org.glavo.purefx.internal.font.TableTag.OS2)).putShort(4, (short) 700);
        byte[] ttcBytes = TestFontBuilder.collection(false, face0, face1).toArray(JAVA_BYTE);
        Path ttc = Files.write(tempDir.resolve("bundle.ttc"), ttcBytes);
        Path untouchedTtc = Files.write(tempDir.resolve("untouched.ttc"), new byte[] { 1, 2, 3, 4 });
        Path unmapped = Files.write(tempDir.resolve("unmapped.ttf"), new byte[] { 1, 2, 3, 4 });

        var regular = new FontStyle(400, 5, false, false, false);
        var bold = new FontStyle(700, 5, false, false, false);
        var entries = List.of(
                new FontDirectoryScanner.Entry("Family", regular, ttc, -1, 0, 0, 0, false, false, false,
                        List.of("Family"), "Full Name", "Family-Regular"),
                new FontDirectoryScanner.Entry("Family", bold, ttc, -1, 0, 0, 0, false, false, false,
                        List.of("Family"), "Family Bold", "Family-Bold"),
                new FontDirectoryScanner.Entry("Untouched", regular, untouchedTtc, -1));
        var synthetic = PureFontFactoryShim.create(entries, Map.of("system", "Family"), Map.of(),
                List.of(unmapped), false);

        var openedRegular = (PureFontFile) synthetic.getFontResource("Family", false, false, false);
        var openedBold = (PureFontFile) synthetic.getFontResource("Family", true, false, false);
        assertNotNull(openedRegular);
        assertNotNull(openedBold);
        assertEquals(0, openedRegular.face().faceIndex());
        assertEquals(1, openedBold.face().faceIndex());
        assertSame(openedRegular, synthetic.getFontResource("System", false, false, false));

        // Unmapped files are not touched on mapped lookups; replacing bytes now still makes them discoverable.
        var lateFont = new TestFontBuilder();
        var lateBytes = lateFont.build().toArray(JAVA_BYTE);
        Path lateFile = Files.write(tempDir.resolve("late.ttf"), lateBytes);
        var lateEntries = FontDirectoryScanner.read(lateFile);
        assertNotNull(lateEntries);
        Files.write(unmapped, lateBytes);
        var families = List.of(synthetic.getFontFamilyNames());
        assertTrue(families.contains("Family"));
        assertSame(openedRegular, synthetic.getFontResource("Family", false, false, false));
        assertSame(openedBold, synthetic.getFontResource("Family", true, false, false));
    }

    @Test
    void excludeDotNamesAndCustomFontDir(@TempDir Path tempDir) throws IOException {
        var fontBytes = new TestFontBuilder().build().toArray(JAVA_BYTE);
        Path fontFile = Files.write(tempDir.resolve("visible.ttf"), fontBytes);
        var regular = new FontStyle(400, 5, false, false, false);
        var entries = List.of(
                new FontDirectoryScanner.Entry(".SF NS", regular, fontFile, 0, 0, 0, 0, false, false, false,
                        List.of(".SF NS"), "System Font Regular", ".SFNS-Regular"));
        var hidden = PureFontFactoryShim.create(entries, Map.of("system", ".SF NS"), Map.of(), List.of(), true);
        assertNotNull(hidden.getFontResource("System", false, false, false));
        var familyNames = List.of(hidden.getFontFamilyNames());
        var fullNames = List.of(hidden.getFontFullNames());
        assertFalse(familyNames.contains(".SF NS"));
        assertFalse(fullNames.contains("System Font Regular"));

        var prevFontDir = System.getProperty("prism.fontdir");
        var prevCache = System.getProperty("purefx.font.indexCacheFile");
        Path cacheFile = tempDir.resolve("should-not-exist.bin");
        try {
            System.setProperty("prism.fontdir", tempDir.toString());
            System.setProperty("purefx.font.indexCacheFile", cacheFile.toString());
            var system = new PureFontFactory();
            assertNotNull(system.getFontResource("Family", false, false, false));
            assertFalse(Files.exists(cacheFile));
        } finally {
            if (prevFontDir == null)
                System.clearProperty("prism.fontdir");
            else
                System.setProperty("prism.fontdir", prevFontDir);
            if (prevCache == null)
                System.clearProperty("purefx.font.indexCacheFile");
            else
                System.setProperty("purefx.font.indexCacheFile", prevCache);
        }
    }

    @Test
    void unnamedOsFallbackResolvesIndexedFaceWithoutScanningUnmapped(@TempDir Path tempDir) throws IOException {
        Path primaryFile = Files.write(tempDir.resolve("primary.ttf"), new TestFontBuilder().build().toArray(JAVA_BYTE));
        Path fbFile = Files.write(tempDir.resolve("emoji-fallback.ttf"), new TestFontBuilder().build().toArray(JAVA_BYTE));
        Path unmapped = Files.write(tempDir.resolve("unmapped.ttf"), new byte[] { 1, 2, 3, 4 });
        var regular = new FontStyle(400, 5, false, false, false);
        var entries = List.of(
                new FontDirectoryScanner.Entry("Primary", regular, primaryFile, 0, 0, 0, 0, false, false, false,
                        List.of("Primary"), "Primary Regular", "Primary-Regular"),
                new FontDirectoryScanner.Entry("EmojiFace", regular, fbFile, 0, 0, 0, 0, false, false, false,
                        List.of("EmojiFace"), "EmojiFace Regular", "EmojiFace-Regular"));
        var fallbacksMap = new java.util.LinkedHashMap<String, Path>();
        fallbacksMap.put(null, fbFile);
        var synthetic = PureFontFactoryShim.create(entries, Map.of("system", "Primary"), fallbacksMap,
                List.of(unmapped), false);
        var primary = (PureFontFile) synthetic.getFontResource("Primary", false, false, false);
        var fbInfo = synthetic.getFallbacks(primary);
        assertEquals("EmojiFace Regular", fbInfo.getFontNames()[0]);
        assertNotNull(synthetic.getFontResource(fbInfo.getFontNames()[0], fbInfo.getFontFiles()[0], false));
        // Passing the raw filename should also hit the indexed file directly without resolving unmappedFiles.
        assertNotNull(synthetic.getFontResource(fbFile.getFileName().toString(), fbFile.toString(), false));

        // Verify unmappedFiles was NOT touched by replacing it with a valid font and discovering it now.
        var lateFile = Files.write(tempDir.resolve("late.ttf"), new TestFontBuilder().build().toArray(JAVA_BYTE));
        assertNotNull(FontDirectoryScanner.read(lateFile));
        Files.write(unmapped, new TestFontBuilder().build().toArray(JAVA_BYTE));
        assertTrue(List.of(synthetic.getFontFullNames()).contains("Full Name"));
    }

    @Test
    void compositeGlyphMapperCachesMissingGlyphs() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var emptyMapper = new com.sun.javafx.font.CharToGlyphMapper() {
            @Override
            public int getGlyphCode(int charCode) {
                calls.incrementAndGet();
                return MISSING_GLYPH;
            }
        };
        var dummy = (PureFontFile) factory.getFontResource("System", false, false, false);
        var countingDummy = new com.sun.javafx.font.FontResource() {
            @Override public String getFullName() { return dummy.getFullName(); }
            @Override public String getPSName() { return dummy.getPSName(); }
            @Override public String getFamilyName() { return dummy.getFamilyName(); }
            @Override public String getStyleName() { return dummy.getStyleName(); }
            @Override public String getLocaleFullName() { return dummy.getLocaleFullName(); }
            @Override public String getLocaleFamilyName() { return dummy.getLocaleFamilyName(); }
            @Override public String getLocaleStyleName() { return dummy.getLocaleStyleName(); }
            @Override public String getFileName() { return dummy.getFileName(); }
            @Override public Object getPeer() { return dummy.getPeer(); }
            @Override public void setPeer(Object peer) { dummy.setPeer(peer); }
            @Override public boolean isEmbeddedFont() { return false; }
            @Override public boolean isBold() { return false; }
            @Override public boolean isItalic() { return false; }
            @Override public boolean isColorGlyph(int glyphCode) { return false; }
            @Override public int getFeatures() { return 0; }
            @Override public float getAdvance(int glyphCode, float size) { return 0; }
            @Override public float[] getGlyphBoundingBox(int glyphCode, float size, float[] retArr) { return new float[4]; }
            @Override public com.sun.javafx.font.FontStrike getStrike(float size, com.sun.javafx.geom.transform.BaseTransform t) { return dummy.getStrike(size, t); }
            @Override public com.sun.javafx.font.FontStrike getStrike(float size, com.sun.javafx.geom.transform.BaseTransform t, int aa) { return dummy.getStrike(size, t, aa); }
            @Override public java.util.Map<com.sun.javafx.font.FontStrikeDesc, java.lang.ref.WeakReference<com.sun.javafx.font.FontStrike>> getStrikeMap() { return dummy.getStrikeMap(); }
            @Override public int getDefaultAAMode() { return FontResource.AA_GREYSCALE; }
            @Override public com.sun.javafx.font.CharToGlyphMapper getGlyphMapper() { return emptyMapper; }
            @Override public boolean equals(Object obj) { return obj == this; }
            @Override public int hashCode() { return System.identityHashCode(this); }
        };
        var countingComposite = new com.sun.javafx.font.CompositeFontResource() {
            @Override public int getNumSlots() { return 1; }
            @Override public FontResource getSlotResource(int slot) { return countingDummy; }
            @Override public int getSlotForFont(String fontName) { return -1; }
            @Override public int addSlotFont(FontResource fr) { return -1; }
            @Override public String getFullName() { return "EmptyComposite"; }
            @Override public String getPSName() { return "EmptyComposite"; }
            @Override public String getFamilyName() { return "EmptyComposite"; }
            @Override public String getStyleName() { return "Regular"; }
            @Override public String getLocaleFullName() { return "EmptyComposite"; }
            @Override public String getLocaleFamilyName() { return "EmptyComposite"; }
            @Override public String getLocaleStyleName() { return "Regular"; }
            @Override public String getFileName() { return "memory:empty"; }
            @Override public Object getPeer() { return null; }
            @Override public void setPeer(Object peer) {}
            @Override public boolean isEmbeddedFont() { return false; }
            @Override public boolean isBold() { return false; }
            @Override public boolean isItalic() { return false; }
            @Override public boolean isColorGlyph(int glyphCode) { return false; }
            @Override public int getFeatures() { return 0; }
            @Override public float getAdvance(int glyphCode, float size) { return 0; }
            @Override public float[] getGlyphBoundingBox(int glyphCode, float size, float[] retArr) { return retArr == null ? new float[4] : retArr; }
            @Override public com.sun.javafx.font.FontStrike getStrike(float size, com.sun.javafx.geom.transform.BaseTransform t) { return dummy.getStrike(size, t); }
            @Override public com.sun.javafx.font.FontStrike getStrike(float size, com.sun.javafx.geom.transform.BaseTransform t, int aa) { return dummy.getStrike(size, t, aa); }
            @Override public java.util.Map<com.sun.javafx.font.FontStrikeDesc, java.lang.ref.WeakReference<com.sun.javafx.font.FontStrike>> getStrikeMap() { return dummy.getStrikeMap(); }
            @Override public int getDefaultAAMode() { return FontResource.AA_GREYSCALE; }
            @Override public com.sun.javafx.font.CharToGlyphMapper getGlyphMapper() { return new com.sun.javafx.font.CompositeGlyphMapper(this); }
        };
        var mapper = countingComposite.getGlyphMapper();
        assertEquals(com.sun.javafx.font.CharToGlyphMapper.MISSING_GLYPH, mapper.charToGlyph(0x1F600));
        int afterFirst = calls.get();
        assertTrue(afterFirst >= 1);
        assertEquals(com.sun.javafx.font.CharToGlyphMapper.MISSING_GLYPH, mapper.charToGlyph(0x1F600));
        assertEquals(afterFirst, calls.get());
    }

    @Test
    void systemFamiliesAndFallbacks() {
        var system = new PureFontFactory();
        assertFalse(system.getSystemFontDir().isEmpty());
        var primary = (PureFontFile) system.getFontResource("System", false, false, false);
        var fallbacks = system.getFallbacks(primary);
        assertFalse(fallbacks.containsName(primary.getFullName()));
        assertTrue(fallbacks.getFonts().length <= 125);
        assertTrue(List.of(system.getFontFullNames()).contains("System Regular"));
    }

    @Test
    void fallbackOrderSurvivesReleasedDiscoveryEntries(@TempDir Path directory) throws IOException {
        Path gammaPath = Files.write(directory.resolve("gamma.ttf"), new TestFontBuilder().build().toArray(JAVA_BYTE));
        Path alphaPath = Files.write(directory.resolve("alpha.ttf"), new TestFontBuilder().build().toArray(JAVA_BYTE));
        Path unmappedPath = Files.write(directory.resolve("unmapped.ttf"),
                new TestFontBuilder().build().toArray(JAVA_BYTE));
        var regular = new FontStyle(400, 5, false, false, false);
        var faces = List.of(
                new FontDirectoryScanner.Entry("Gamma", regular, gammaPath, 0),
                new FontDirectoryScanner.Entry("Alpha", regular, alphaPath, 0),
                new FontDirectoryScanner.Entry("Gamma", regular, gammaPath, 0));
        var isolated = PureFontFactoryShim.create(faces, Map.of(), Map.of(), List.of(unmappedPath), false);
        var before = isolated.getFallbacks(null);
        assertArrayEquals(new String[] { "Gamma", "Alpha" }, before.getFontNames());
        assertNotNull(isolated.getFontResource("Family", false, false, false));
        var after = isolated.getFallbacks(null);
        assertArrayEquals(new String[] { "Gamma", "Alpha" }, after.getFontNames());
    }
}
