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
import com.sun.javafx.font.FontStrike;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.scene.text.GlyphList;
import com.sun.javafx.text.TextRun;
import com.sun.prism.ResourceFactory;
import com.sun.prism.Texture;
import com.sun.prism.Texture.WrapMode;
import com.sun.prism.paint.Color;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.fx.PureFontFile;
import org.glavo.purefx.internal.prism.sw.GlyphMaskCache;
import org.glavo.purefx.internal.prism.sw.SWResourceFactory;
import org.junit.jupiter.api.Test;
import test.com.sun.javafx.sg.prism.TestGraphics;

import java.util.ArrayList;
import java.util.Arrays;

import static com.sun.javafx.geom.transform.BaseTransform.IDENTITY_TRANSFORM;
import static org.glavo.purefx.internal.font.TableTag.COLR;
import static org.glavo.purefx.internal.font.TableTag.CPAL;
import static org.glavo.purefx.internal.prism.sw.GlyphMaskCache.blendLCD;
import static org.junit.jupiter.api.Assertions.*;
import static test.org.glavo.purefx.font.TestFontBuilder.*;

class GlyphMaskCacheTest {
    private final GlyphMaskCache cache = new GlyphMaskCache();
    private final ArrayList<Draw> draws = new ArrayList<>();

    private record Draw(int x, int y, int width, int height, byte[] pixels, int channels, Color override) {}

    private void draw(int x, int y, int width, int height, byte[] pixels, int channels, Color override) {
        assertEquals(width * height * channels, pixels.length);
        draws.add(new Draw(x, y, width, height, pixels, channels, override));
    }

    private static TextRun run(int... glyphs) {
        var run = new TextRun(0, glyphs.length, (byte) 0, false, 0, null, 0, true);
        float[] advances = new float[glyphs.length];
        Arrays.fill(advances, 12);
        run.shape(glyphs.length, glyphs, advances);
        return run;
    }

    @Test
    void transformsOnceAndReusesCoverageAcrossPaintAndSelection() {
        var font = new PureFontFile(FontFace.parse(new TestFontBuilder().build()));
        var strike = font.getStrike(20, IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE);
        var run = run(1, CharToGlyphMapper.INVISIBLE_GLYPH_ID, 1);
        var tx = BaseTransform.getInstance(2, 0, 0, 2, 5, 7);
        cache.draw(run, strike, 10, 20, Color.RED, 2, 3, tx, this::draw);
        assertEquals(2, draws.size());
        var first = draws.getFirst();
        assertEquals(25, first.x);
        assertEquals(31, first.y);
        assertEquals(8, first.width);
        assertEquals(16, first.height);
        assertEquals(1, first.channels);
        assertNull(first.override);
        var last = draws.getLast();
        assertEquals(73, last.x);
        assertSame(Color.RED, last.override);
        assertSame(first.pixels, last.pixels);

        cache.draw(run, font.getStrike(20, tx, FontResource.AA_GREYSCALE), 11, 22, null, 0, 0, tx, this::draw);
        assertEquals(75, draws.getLast().x);
        assertEquals(35, draws.getLast().y);
        assertSame(first.pixels, draws.getLast().pixels);
        assertNull(draws.getLast().override);
    }

    @Test
    void colorAndLCDMasksCanShareARun() {
        var palette = cat(words(0, 1, 1, 1), ints(14), words(0), bytes(255, 0, 0, 128));
        var colr = cat(words(0, 1), ints(14, 20), words(1, 1, 0, 1, 1, 0));
        var font = new PureFontFile(FontFace.parse(new TestFontBuilder().put(CPAL, palette).put(COLR, colr).build()));
        var strike = font.getStrike(20, IDENTITY_TRANSFORM, FontResource.AA_LCD);
        cache.draw(run(1, 2), strike, 0, 12, null, 0, 0, IDENTITY_TRANSFORM, this::draw);
        assertEquals(2, draws.size());
        var emoji = draws.getFirst();
        assertEquals(4, emoji.width);
        assertEquals(4, emoji.channels);
        assertArrayEquals(bytes(128, 0, 0, 128), Arrays.copyOf(emoji.pixels, 4));
        assertEquals(PrismFontFactory.getFontFactory().isLCDTextSupported() ? 3 : 1, draws.getLast().channels);
    }

    @Test
    void softwareRendererResolvesForegroundAndSelectionOnEachDraw() {
        var builder = SVGGlyphTest.svg("<svg><rect width='100' height='100' fill='currentColor'/></svg>");
        var font = new PureFontFile(FontFace.parse(builder.build()));
        var strike = font.getStrike(20, IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE);
        var factory = new SWResourceFactory(null);
        var target = factory.createRTTexture(8, 2, WrapMode.CLAMP_TO_EDGE);
        try {
            var g = target.createGraphics();
            var run = run(1);
            g.setPaint(Color.RED);
            g.drawString(run, strike, 0, 0, null, 0, 0);
            g.setPaint(Color.BLUE);
            g.drawString(run, strike, 2, 0, null, 0, 0);
            g.drawString(run, strike, 4, 0, Color.GREEN, 0, 1);
            g.drawString(run, strike, 6, 0, null, 0, 0);
            int[] pixels = target.getPixels();
            assertEquals(0xffff0000, pixels[0]);
            assertEquals(0xff0000ff, pixels[2]);
            assertEquals(0xff00ff00, pixels[4]);
            assertEquals(0xff0000ff, pixels[6]);
        } finally {
            target.dispose();
            factory.dispose();
        }
    }

    @Test
    void prismTextureUploadUsesForegroundAndSelection() {
        var builder = SVGGlyphTest.svg("<svg><rect width='100' height='100' fill='currentColor'/></svg>");
        var font = new PureFontFile(FontFace.parse(builder.build()));
        var strike = font.getStrike(20, IDENTITY_TRANSFORM, FontResource.AA_GREYSCALE);
        var factory = new SWResourceFactory(null);
        var target = factory.createRTTexture(4, 2, WrapMode.CLAMP_TO_EDGE);
        try {
            var dst = target.createGraphics();
            var g = new TestGraphics(4, 2) {
                @Override
                public ResourceFactory getResourceFactory() {
                    return factory;
                }

                @Override
                public void drawTexture(Texture texture, float x1, float y1, float x2, float y2,
                        float u1, float v1, float u2, float v2) {
                    dst.drawTexture(texture, x1, y1, x2, y2, u1, v1, u2, v2);
                    target.flush();
                }
            };
            g.setPaint(Color.BLUE);
            g.drawColorGlyph(run(1), strike, 0, 0, null, 0, 0);
            g.drawColorGlyph(run(1), strike, 2, 0, Color.RED, 0, 1);
            int[] pixels = target.getPixels();
            assertEquals(0xff0000ff, pixels[0]);
            assertEquals(0xffff0000, pixels[2]);
        } finally {
            target.dispose();
            factory.dispose();
        }
    }

    @Test
    void mixedRunKeepsShapedPositionsAndAppliesTheTransformOnce() {
        var builder = SVGGlyphTest.svg("<svg><rect width='100' height='100' fill='currentColor'/></svg>");
        var font = new PureFontFile(FontFace.parse(builder.build()));
        var tx = BaseTransform.getInstance(2, 0, 0, 2, 5, 7);
        var strike = font.getStrike(20, tx, FontResource.AA_GREYSCALE);
        var factory = new SWResourceFactory(null);
        var target = factory.createRTTexture(136, 18, WrapMode.CLAMP_TO_EDGE);
        try {
            var dst = target.createGraphics();
            var order = new ArrayList<Integer>();
            var g = new TestGraphics(136, 18) {
                @Override
                public ResourceFactory getResourceFactory() {
                    return factory;
                }

                @Override
                public void drawString(GlyphList gl, FontStrike fs, float x, float y,
                        Color selection, int start, int end) {
                    assertFalse(gl.hasColorGlyphs(font));
                    assertEquals(tx, getTransformNoClone());
                    for (int i = 0; i < gl.getGlyphCount(); i++) {
                        assertEquals(gl.getCharOffset(i) * 12f, gl.getPosX(i));
                        order.add(gl.getCharOffset(i));
                    }
                }

                @Override
                public void drawTexture(Texture texture, float x1, float y1, float x2, float y2,
                        float u1, float v1, float u2, float v2) {
                    assertTrue(getTransformNoClone().isIdentity());
                    assertEquals(4f, x2 - x1);
                    assertEquals(11f, y1);
                    order.add((int) (x1 - 7) / 24);
                    dst.drawTexture(texture, x1, y1, x2, y2, u1, v1, u2, v2);
                    target.flush();
                }
            };
            var run = run(2, 1, 1, 2, 2, 1);
            assertTrue(run.hasColorGlyphs(font));
            g.setTransform(tx);
            g.setPaint(Color.BLUE);
            g.drawColorGlyph(run, strike, 1, 2, Color.RED, 2, 3);
            assertEquals(tx, g.getTransformNoClone());
            assertEquals(java.util.List.of(0, 1, 2, 3, 4, 5), order);
            int[] pixels = target.getPixels();
            assertEquals(0xff0000ff, pixels[11 * 136 + 31]);
            assertEquals(0xffff0000, pixels[11 * 136 + 55]);
            assertEquals(0xff0000ff, pixels[11 * 136 + 127]);
        } finally {
            target.dispose();
            factory.dispose();
        }
    }

    @Test
    void lcdContrastAndPremultipliedFallback() {
        int black = 0xff000000, white = 0xffffffff;
        assertEquals(black, blendLCD(black, white, 0, 0, 0));
        assertEquals(0xffff0000, blendLCD(black, white, 255, 0, 0));
        assertEquals(0xff00ff00, blendLCD(black, white, 0, 255, 0));
        assertEquals(0xff0000ff, blendLCD(black, white, 0, 0, 255));
        int gray = blendLCD(black, white, 128, 128, 128);
        assertTrue((gray & 255) > 128);
        assertEquals(gray, blendLCD(black, 0x80808080, 255, 255, 255));
        assertEquals(0x55555555, blendLCD(0, white, 255, 0, 0));
        assertEquals(0x80402010, blendLCD(0, 0x80402010, 255, 255, 255));
        assertEquals(0x80402010, blendLCD(0x80402010, 0, 255, 255, 255));
    }
}
