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
import com.sun.javafx.font.Glyph;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.paint.Color;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.fx.PureFontFile;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.glavo.purefx.internal.font.TableTag.*;
import static org.junit.jupiter.api.Assertions.*;
import static test.org.glavo.purefx.font.TestFontBuilder.*;

class SVGGlyphTest {
    static TestFontBuilder svg(String xml) {
        return svg(xml.getBytes(UTF_8));
    }

    private static TestFontBuilder svg(byte[] xml) {
        var table = cat(words(0), ints(10, 0), words(1, 1, 3), ints(14, xml.length), xml);
        return new TestFontBuilder().put(SVG, table);
    }

    private static PureFontFile font(TestFontBuilder builder) {
        return new PureFontFile(FontFace.parse(builder.build()));
    }

    private static Glyph glyph(TestFontBuilder builder) {
        return font(builder).getStrike(20, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE).getGlyph(1);
    }

    private static byte[] pixel(byte[] data, int offset) {
        return Arrays.copyOfRange(data, 4 * offset, 4 * offset + 4);
    }

    @Test
    void sharedCompressedDocumentUsesTheSelectedSubtreeAndTheBaselineOrigin() throws IOException {
        var out = new ByteArrayOutputStream();
        try (var gzip = new GZIPOutputStream(out)) {
            gzip.write("""
                    <svg viewBox="0 0 2000 2000">
                      <defs><linearGradient id="g">
                        <stop offset="0" stop-color="var(--color0)"/>
                        <stop offset="1" stop-color="var(--color0)"/>
                      </linearGradient></defs>
                      <g transform="translate(100 -300)">
                        <rect id="glyph1" width="200" height="200" fill="url(#g)"/>
                        <rect id="glyph2" x="250" width="100" height="200" fill="var(--color1, #ff00aa)"/>
                      </g>
                    </svg>
                    """.getBytes(UTF_8));
        }
        var palette = cat(words(0, 1, 1, 1), ints(14), words(0), bytes(0, 0, 255, 128));
        var font = font(svg(out.toByteArray()).put(CPAL, palette));
        assertTrue(font.isColorGlyph(1));
        var strike = font.getStrike(20, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE);
        var a = strike.getGlyph(1);
        assertArrayEquals(bytes(0, 0, 128, 128), pixel(a.getPixelData(), 0));
        assertEquals(16, a.getWidth());
        assertEquals(4, a.getHeight());
        assertEquals(2, a.getOriginX());
        assertEquals(-6, a.getOriginY());
        assertEquals(4f, a.getBBox().getWidth());
        assertTrue(a.getShape().contains(3, -5));
        var b = strike.getGlyph(2);
        assertArrayEquals(bytes(170, 0, 255, 255), pixel(b.getPixelData(), 0));
        assertEquals(7, b.getOriginX());
        assertEquals(8, b.getWidth());
        assertEquals(4f, a.getBBox().getWidth());
        assertNull(font.face().svgArtwork(3));
    }

    @Test
    void dynamicForegroundSurvivesCacheReuseAndDeviceScaling() {
        var font = font(svg("<svg><rect width='200' height='100' y='-100' fill='var(--color2, currentColor)'/></svg>"));
        var strike = font.getStrike(20, BaseTransform.getScaleInstance(2, 2), FontResource.AA_LCD);
        var glyph = strike.getGlyph(1);
        assertFalse(glyph.isLCDGlyph());
        assertEquals(4f, glyph.getBBox().getWidth());
        var red = glyph.getPixelData(0, Color.RED);
        assertEquals(8 * 4, glyph.getWidth());
        assertEquals(-4, glyph.getOriginY());
        assertSame(red, glyph.getPixelData(0, Color.RED));
        assertArrayEquals(bytes(0, 0, 255, 255), pixel(red, 0));
        assertArrayEquals(bytes(255, 0, 0, 255), pixel(glyph.getPixelData(0, Color.BLUE), 0));
        assertArrayEquals(bytes(0, 0, 0, 255), pixel(glyph.getPixelData(), 0));
        assertArrayEquals(bytes(0, 0, 255, 255), pixel(red, 0));
    }

    @Test
    void isolatedGroupsClipReferencedPathsAndApplyOpacityOnce() {
        var glyph = glyph(svg("""
                <svg>
                  <style>.ink {fill: #0f0}</style>
                  <defs>
                    <path id="box" class="ink" d="M0 0h200v200h-200z"/>
                    <clipPath id="clip"><rect x="50" width="100" height="200"/></clipPath>
                  </defs>
                  <g opacity=".5" clip-path="url(#clip)">
                    <use href="#box"/><use href="#box"/>
                  </g>
                </svg>
                """));
        var pixels = glyph.getPixelData();
        assertEquals(1, glyph.getOriginX());
        assertEquals(8, glyph.getWidth());
        assertEquals(4, glyph.getHeight());
        assertArrayEquals(bytes(0, 128, 0, 128), pixel(pixels, 1));
    }

    @Test
    void strokedArcAndRadialGradient() {
        var glyph = glyph(svg("""
                <svg>
                  <defs><radialGradient id="g">
                    <stop offset="0" stop-color="red"/><stop offset="1" stop-color="blue"/>
                  </radialGradient></defs>
                  <path d="M50 250A200 200 0 1 0 450 250A200 200 0 1 0 50 250Z"
                        fill="url(#g)" stroke="lime" stroke-width="100"/>
                </svg>
                """));
        byte[] pixels = glyph.getPixelData();
        assertEquals(40, glyph.getWidth());
        assertEquals(10, glyph.getHeight());
        assertTrue((pixel(pixels, 44)[2] & 255) > 160);
        assertTrue((pixel(pixels, 40)[1] & 255) > 160);
        assertTrue((pixel(pixels, 42)[0] & 255) > 120);
    }

    @Test
    void blendModesAndEvenOddHolesArePreserved() {
        var glyph = glyph(svg("""
                <svg>
                  <rect width="200" height="200" fill="yellow"/>
                  <path style="mix-blend-mode:multiply" fill="cyan" fill-rule="evenodd"
                        d="M0 0H200V200H0Z M50 50H150V150H50Z"/>
                </svg>
                """));
        var pixels = glyph.getPixelData();
        assertArrayEquals(bytes(0, 255, 0, 255), pixel(pixels, 0));
        assertArrayEquals(bytes(0, 255, 255, 255), pixel(pixels, 5));
    }

    @Test
    void colrTakesPrecedenceAndBrokenLayersFallThrough() {
        String xml = "<svg><rect width='50' height='50' fill='blue'/></svg>";
        var colr = cat(words(0, 1), ints(14, 20), words(1, 1, 0, 1, 1, 0xffff));
        var layers = glyph(svg(xml).put(COLR, colr).put(CPAL, cat(words(0, 1, 1, 1), ints(14), words(0), ints(0))));
        assertArrayEquals(bytes(0, 0, 255, 255), pixel(layers.getPixelData(0, Color.RED), 0));
        var cyclic = cat(words(1, 0), ints(0, 0), words(0), ints(34, 0, 0, 0, 0, 1), words(1), ints(10),
                bytes(11, 0, 1));
        assertArrayEquals(bytes(255, 0, 0, 255), glyph(svg(xml).put(COLR, cyclic)).getPixelData());
    }

    @Test
    void corruptDirectoryDoesNotBreakGlyphClassification() {
        var font = font(new TestFontBuilder().put(SVG, bytes(0)));
        assertFalse(font.isColorGlyph(1));
        var strike = font.getStrike(20, BaseTransform.IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE);
        assertTrue(strike.getGlyph(1).getPixelData().length > 0);
    }

    @Test
    void unavailableArtworkFallsBackToTheMonochromeContour() {
        for (String xml : new String[] {
            "<svg><g></svg>", "<svg><use id='loop' href='#loop'/></svg>",
            "<svg><rect id='glyph2' width='50' height='50'/></svg>",
            "<svg><path d='L1 2'/></svg>", "<svg><image href='external.png'/></svg>",
            "<svg>" + "<g>".repeat(100) + "</g>".repeat(100) + "</svg>" }) {
            var glyph = glyph(svg(xml));
            byte[] pixels = glyph.getPixelData();
            assertEquals(8, glyph.getHeight(), xml);
            assertEquals(4f, glyph.getBBox().getWidth());
            assertArrayEquals(bytes(0, 0, 0, 255), pixel(pixels, 1));
        }
    }
}
