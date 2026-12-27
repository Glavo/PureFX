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
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.text.TextRun;
import com.sun.prism.paint.Color;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.fx.PureFontFile;
import org.glavo.purefx.internal.prism.sw.GlyphMaskCache;
import org.junit.jupiter.api.Test;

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
    void colorAndLcdMasksCanShareARun() {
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
