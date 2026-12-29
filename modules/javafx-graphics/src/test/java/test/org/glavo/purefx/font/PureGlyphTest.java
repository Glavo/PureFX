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

import com.sun.javafx.font.CharToGlyphMapper;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.Glyph;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.geom.Point2D;
import com.sun.javafx.geom.transform.BaseTransform;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.fx.PureFontFile;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.Base64;

import static org.glavo.purefx.internal.font.TableTag.*;
import static org.junit.jupiter.api.Assertions.*;
import static test.org.glavo.purefx.font.TestFontBuilder.*;

class PureGlyphTest {
    private static PureFontFile font(TestFontBuilder builder) {
        return new PureFontFile(FontFace.parse(builder.build()));
    }

    private static Glyph glyph(TestFontBuilder builder) {
        return font(builder).getStrike(20, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE).getGlyph(1);
    }

    private static PureFontFile fixture(String path) throws IOException {
        try (var stream = PureGlyphTest.class.getResourceAsStream(path)) {
            assertNotNull(stream);
            return new PureFontFile(FontFace.parse(MemorySegment.ofArray(stream.readAllBytes())));
        }
    }

    @Test
    void transformedWOFF2MatchesTrueTypeCoverage() throws IOException {
        var ttf = fixture("triplets.ttf").getStrike(17, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE);
        var woff = fixture("triplets.woff2").getStrike(17, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE);
        for (int code = 1; code <= 128; code++) {
            var a = ttf.getGlyph(code);
            var b = woff.getGlyph(code);
            assertArrayEquals(a.getPixelData(), b.getPixelData());
            assertTrue(a.getWidth() > 0 && a.getHeight() > 0);
            assertEquals(a.getOriginX(), b.getOriginX());
            assertEquals(a.getOriginY(), b.getOriginY());
            assertEquals(a.getWidth() * a.getHeight(), a.getPixelData().length);
        }
    }

    @Test
    void oversizedGlyphKeepsItsOutlineWithoutAllocatingAFullMask() {
        var strike = font(new TestFontBuilder()).getStrike(100_000, BaseTransform.IDENTITY_TRANSFORM,
                FontResource.AA_GREYSCALE);
        var glyph = strike.getGlyph(1);
        assertEquals(0, glyph.getPixelData().length);
        assertEquals(40_000, glyph.getShape().getBounds().getHeight(), .01);
    }

    @Test
    void userGeometryAndDeviceCoverageUseDifferentTransforms() {
        var strike = font(new TestFontBuilder()).getStrike(20,
                BaseTransform.getInstance(0, 2, -2, 0, 50, 70), FontResource.AA_GREYSCALE);
        var glyph = strike.getGlyph(1);
        assertEquals(12, glyph.getAdvance(), .001);
        assertEquals(0, glyph.getPixelXAdvance());
        assertEquals(24, glyph.getPixelYAdvance(), .001);
        assertEquals(4, glyph.getBBox().getWidth(), .001);
        assertEquals(-8, glyph.getBBox().getMinY(), .001);
        assertTrue(glyph.getShape().contains(2, -4));
        var mask = glyph.getPixelData();
        assertEquals(16, glyph.getWidth());
        assertEquals(8, glyph.getHeight());
        assertEquals(0, glyph.getOriginX());
        assertEquals(0, glyph.getOriginY());
        assertEquals(128, mask.length);
        for (byte sample : mask)
            assertEquals(255, sample & 255);
        assertEquals(0, strike.getGlyph(0).getPixelData().length);
        assertEquals(0, strike.getGlyph(CharToGlyphMapper.INVISIBLE_GLYPH_ID).getAdvance());
    }

    @Test
    void grayscaleFitsVerticalStemsAndPreservesFractionalHorizontalPositions() {
        var strike = font(new TestFontBuilder()).getStrike(17, BaseTransform.IDENTITY_TRANSFORM,
                FontResource.AA_GREYSCALE);
        Glyph glyph = strike.getGlyph(1);
        byte[] mask = glyph.getPixelData();
        assertEquals(-7, glyph.getOriginY());
        assertEquals(7, glyph.getHeight());
        assertEquals(4, glyph.getWidth());
        assertTrue((mask[3] & 255) > 0 && (mask[3] & 255) < 255);
        var point = new Point2D(-.75f, 2.1f);
        int phase = strike.getQuantizedPosition(point);
        assertEquals(-1, point.x);
        assertEquals(2, point.y);
        if (PrismFontFactory.getFontFactory().getSubPixelMode() != 0) {
            assertNotEquals(0, phase);
            assertFalse(Arrays.equals(mask, glyph.getPixelData(phase)));
            assertArrayEquals(mask, glyph.getPixelData(0));
        }
        var curved = strike.getGlyph(3);
        assertTrue(curved.getPixelData().length > 0);
        assertTrue(curved.getBBox().getHeight() > 0);
    }

    @Test
    void deviceProgramsAffectCoverageButNotDesignMetrics() {
        var program = TrueTypeHintingVMTest.font(bytes(0, 0xb1, 0, 64, 0x48));
        var plain = TrueTypeHintingVMTest.font(bytes(0, 0xb1, 0, 64, 0x48)).put(GASP, words(1, 1, 65535, 2));
        var tx = BaseTransform.getScaleInstance(2, 2);
        Glyph fitted = font(program).getStrike(6, tx, FontResource.AA_GREYSCALE).getGlyph(0);
        Glyph unhinted = font(plain).getStrike(6, tx, FontResource.AA_GREYSCALE).getGlyph(0);
        assertEquals(unhinted.getAdvance(), fitted.getAdvance());
        assertEquals(unhinted.getBBox(), fitted.getBBox());
        assertFalse(Arrays.equals(unhinted.getPixelData(), fitted.getPixelData()));
        Glyph physical = font(program).getStrike(12, BaseTransform.IDENTITY_TRANSFORM,
                FontResource.AA_GREYSCALE).getGlyph(0);
        assertArrayEquals(physical.getPixelData(), fitted.getPixelData());
    }

    @Test
    void symmetricSmoothingDoesNotForceGridFittingAtScaledSize() {
        var program = bytes(0, 0xb1, 0, 64, 0x48);
        var ranges = words(1, 3, 8, 0x0e, 16, 0x07, 65535, 0x0b);
        var face = font(TrueTypeHintingVMTest.font(program).put(GASP, ranges));
        var plain = font(TrueTypeHintingVMTest.font(program).put(GASP, words(1, 1, 65535, 0)));
        var tx = BaseTransform.getScaleInstance(1.5, 1.5);
        Glyph scaled = face.getStrike(14, tx, FontResource.AA_GREYSCALE).getGlyph(0);
        Glyph expected = plain.getStrike(14, tx, FontResource.AA_GREYSCALE).getGlyph(0);
        assertArrayEquals(expected.getPixelData(), scaled.getPixelData());
        assertEquals(expected.getOriginY(), scaled.getOriginY());
        assertEquals(expected.getAdvance(), scaled.getAdvance());
        var identity = BaseTransform.IDENTITY_TRANSFORM;
        Glyph fitted = face.getStrike(14, identity, FontResource.AA_GREYSCALE).getGlyph(0);
        Glyph unhinted = plain.getStrike(14, identity, FontResource.AA_GREYSCALE).getGlyph(0);
        assertFalse(Arrays.equals(unhinted.getPixelData(), fitted.getPixelData()));
    }

    @Test
    void automaticFittingUsesTheBearingWithoutMovingTheDesignOutline() {
        var glyph = glyph(new TestFontBuilder());
        assertEquals(0, glyph.getBBox().getMinX());
        var mask = glyph.getPixelData();
        assertEquals(0, glyph.getOriginX());
        assertEquals(5, glyph.getWidth());
        assertEquals(8, glyph.getHeight());
        assertEquals(255, (mask[0] & 255) + (mask[4] & 255), 1);
        assertEquals(255 * (12 * 20f / 1000), mask[4] & 255, 4);
    }

    private static TestFontBuilder alignedRectangle() {
        var builder = new TestFontBuilder();
        // Match the left side bearing of glyph 1 to its zero xMin.
        builder.table(HMTX)[7] = 0;
        return builder;
    }

    @Test
    void overlappingContoursUseFourByFourGrayscaleSamples() {
        var builder = new TestFontBuilder();
        var plain = glyph(builder);
        // OVERLAP_SIMPLE on the first point of glyph 1.
        builder.table(GLYF)[14] |= 0x40;
        var overlap = glyph(builder);
        assertArrayEquals(bytes(195, 255, 255, 255, 59), Arrays.copyOf(plain.getPixelData(), 5));
        assertArrayEquals(bytes(196, 255, 255, 255, 60), Arrays.copyOf(overlap.getPixelData(), 5));
        assertEquals(plain.getOriginX(), overlap.getOriginX());
        assertEquals(plain.getOriginY(), overlap.getOriginY());
        assertEquals(plain.getAdvance(), overlap.getAdvance());
    }

    @Test
    void quadraticGlyphUsesDeviceGridCoverage() {
        var strike = font(new TestFontBuilder()).getStrike(20, BaseTransform.IDENTITY_TRANSFORM,
                FontResource.AA_GREYSCALE);
        var curved = strike.getGlyph(3);
        assertArrayEquals(bytes(
                237, 197, 76, 0,
                255, 255, 255, 76,
                255, 255, 255, 197,
                255, 255, 255, 237,
                255, 255, 255, 237,
                255, 255, 255, 197,
                255, 255, 255, 76,
                237, 197, 77, 0), curved.getPixelData());
        assertEquals(0, curved.getOriginX());
        assertEquals(-8, curved.getOriginY());
    }

    @Test
    void lcdSamplesIndependentSubpixelApertures() {
        var font = font(alignedRectangle());
        var strike = font.getStrike(20, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_LCD);
        var glyph = strike.getGlyph(1);
        var mask = glyph.getPixelData();
        if (!PrismFontFactory.getFontFactory().isLCDTextSupported()) {
            assertFalse(glyph.isLCDGlyph());
            return;
        }
        assertNotEquals(strike, font.getStrike(20, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE));
        assertTrue(glyph.isLCDGlyph());
        assertEquals(18, glyph.getWidth());
        assertEquals(8, glyph.getHeight());
        assertEquals(-1, glyph.getOriginX());
        assertEquals(18 * 8, mask.length);
        boolean bgr = "bgr".equalsIgnoreCase(System.getProperty("prism.lcdorder"));
        // The outer apertures are offset by 21/64 pixel on each side.
        assertEquals(83, mask[bgr ? 0 : 2] & 255);
        assertEquals(171, mask[bgr ? 5 : 3] & 255);
        assertEquals(171, mask[bgr ? 12 : 14] & 255);
        assertEquals(83, mask[bgr ? 17 : 15] & 255);
        assertEquals(255, mask[7] & 255);
    }

    private static byte[] palette() {
        return cat(words(0, 2, 1, 2), ints(14), words(0), bytes(0, 0, 255, 128, 255, 0, 0, 255));
    }

    @Test
    void colrLayersReturnPremultipliedBGRA() {
        var colr = cat(words(0, 1), ints(14, 20), words(2, 1, 0, 2, 1, 0, 2, 1));
        var glyph = glyph(new TestFontBuilder().put(CPAL, palette()).put(COLR, colr));
        var pixels = glyph.getPixelData();
        assertEquals(10 * 4, glyph.getWidth());
        assertEquals(-10, glyph.getOriginY());
        assertEquals(10, glyph.getHeight());
        assertArrayEquals(bytes(255, 0, 0, 255), Arrays.copyOfRange(pixels, 24, 28));
        assertArrayEquals(bytes(0, 0, 128, 128), Arrays.copyOfRange(pixels, 80, 84));
    }

    @Test
    void colrV1ClipsTransformedGradients() {
        var stops = cat(bytes(0), words(2, 0, 0, 16384, 16384, 1, 16384));
        var linear = cat(bytes(4, 0, 0, 16), words(0, 0, 200, 0, 0, 400), stops);
        var translated = cat(bytes(14, 0, 0, 8), words(100, 50), bytes(10, 0, 0, 6, 0, 1), linear);
        var colr = cat(words(1, 0), ints(0, 0), words(0), ints(34, 0, 0, 0, 0, 1), words(1), ints(10), translated);
        var glyph = glyph(new TestFontBuilder().put(CPAL, palette()).put(COLR, colr));
        var pixels = glyph.getPixelData();
        assertEquals(2, glyph.getOriginX());
        assertEquals(-9, glyph.getOriginY());
        assertEquals(4 * 4, glyph.getWidth());
        assertEquals(8, glyph.getHeight());
        assertTrue((pixels[0] & 255) < (pixels[12] & 255));
        assertTrue((pixels[2] & 255) > (pixels[14] & 255));
        assertTrue((pixels[3] & 255) < (pixels[15] & 255));
    }

    @Test
    void malformedColorGraphFallsBackToPremultipliedMonochrome() {
        var cyclic = cat(words(1, 0), ints(0, 0), words(0), ints(34, 0, 0, 0, 0, 1), words(1), ints(10),
                bytes(11, 0, 1));
        var glyph = glyph(alignedRectangle().put(COLR, cyclic));
        byte[] data = glyph.getPixelData();
        assertEquals(4 * 4, glyph.getWidth());
        assertEquals(8, glyph.getHeight());
        assertArrayEquals(bytes(0, 0, 0, 255), Arrays.copyOf(data, 4));
    }

    @Test
    void bitmapBearingsUseTheCorrectOriginForEachFormat() {
        var png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg==");
        var record = cat(bytes(1, 1, -1, 1, 1), ints(png.length), png);
        var cblc = cat(ints(0x30000, 1, 56, 24, 1, 0), new byte[24], words(1, 1),
                bytes(20, 20, 32, 1), words(1, 1), ints(8), words(1, 17), ints(4, 0, record.length));
        var svg = glyph(SVGGlyphTest.svg("<svg><rect width='50' height='50' fill='blue'/></svg>")
                .put(CBLC, cblc).put(CBDT, cat(ints(0x30000), record)));
        assertArrayEquals(bytes(255, 0, 0, 255), svg.getPixelData());
        var cbdt = glyph(SVGGlyphTest.svg("<svg><path d='!' /></svg>")
                .put(CBLC, cblc).put(CBDT, cat(ints(0x30000), record)));
        assertArrayEquals(bytes(0, 0, 255, 255), cbdt.getPixelData());
        assertEquals(-1, cbdt.getOriginX());
        assertEquals(-1, cbdt.getOriginY());

        int[] offsets = new int[13];
        Arrays.fill(offsets, 2, offsets.length, 56 + 8 + png.length);
        offsets[0] = offsets[1] = 56;
        var sbix = cat(words(1, 1), ints(1, 12), words(20, 72), ints(offsets), words(-1, 1), ints(0x706e6720), png);
        var apple = glyph(new TestFontBuilder().put(SBIX, sbix));
        assertArrayEquals(bytes(0, 0, 255, 255), apple.getPixelData());
        assertEquals(-1, apple.getOriginX());
        assertEquals(-2, apple.getOriginY());
    }
}
