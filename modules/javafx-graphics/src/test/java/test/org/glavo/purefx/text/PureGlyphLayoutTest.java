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

package test.org.glavo.purefx.text;

import com.sun.javafx.font.PGFont;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.scene.text.TextLayout;
import com.sun.javafx.scene.text.TextSpan;
import com.sun.javafx.text.PrismTextLayout;
import com.sun.javafx.text.TextRun;
import java.io.ByteArrayInputStream;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import javafx.scene.layout.Region;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.TableTag;
import org.glavo.purefx.internal.font.model.FontResourceID;
import org.glavo.purefx.internal.text.FontEntry;
import org.glavo.purefx.internal.text.FontFallbackChain;
import org.glavo.purefx.internal.text.RunShaper;
import org.glavo.purefx.internal.text.TextStyle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PureGlyphLayoutTest {
    private static final String EMOJI = "\ud83d\udc69\u200d\ud83d\udcbb";
    private static PGFont font;

    @BeforeAll
    static void loadFont() {
        var fonts = PrismFontFactory.getFontFactory().loadEmbeddedFont(null,
                new ByteArrayInputStream(ShapingFont.bytes()), 20, false, false);
        assertNotNull(fonts);
        assertEquals(1, fonts.length);
        font = fonts[0];
    }

    private static PrismTextLayout layout(String text) {
        var layout = new PrismTextLayout(0);
        layout.setContent(text, font);
        return layout;
    }

    private static TextRun onlyRun(PrismTextLayout layout) {
        var runs = layout.getRuns();
        assertEquals(1, runs.length);
        return (TextRun) runs[0];
    }

    private static void glyphs(TextRun run, int... expected) {
        assertEquals(expected.length, run.getGlyphCount());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], run.getGlyphCode(i), "glyph " + i);
        }
    }

    @Test
    void ligatureRetainsInteriorCaretAndHitStops() {
        var layout = layout("fi");
        var run = onlyRun(layout);
        glyphs(run, 20);
        assertEquals(12, run.getWidth());
        assertEquals(6, run.getXAtOffset(0, false));
        assertEquals(6, assertInstanceOf(TextLayout.CaretGeometry.Single.class, layout.getCaretGeometry(1, true)).x());
        assertEquals(1, layout.getHitInfo(5, 1).getInsertionIndex());
        assertEquals(1, layout.getHitInfo(7, 1).getCharIndex());
        assertEquals(2, layout.getHitInfo(11, 1).getInsertionIndex());
        var selected = new float[2];
        layout.getRange(1, 2, TextLayout.TYPE_TEXT, (left, top, right, bottom) -> {
            selected[0] = left;
            selected[1] = right;
        });
        assertArrayEquals(new float[] { 6, 12 }, selected);
    }

    @Test
    void gposOffsetsAreIndependentOfAdvances() {
        var pair = onlyRun(layout("AV"));
        glyphs(pair, 2, 3);
        assertEquals(10, pair.getPosX(1));
        assertEquals(22, pair.getWidth());
        var mark = onlyRun(layout("A\u0301"));
        glyphs(mark, 2, 7);
        assertEquals(0, mark.getCharOffset(1));
        assertEquals(2, mark.getPosX(1));
        assertEquals(-8, mark.getPosY(1));
        assertEquals(12, mark.getAdvance(0));
        assertEquals(0, mark.getAdvance(1));
        assertEquals(12, mark.getXAtOffset(1, false));
    }

    @Test
    void arabicJoiningAndVisualOrderRespectRunOffsets() {
        var layout = layout("A\u0628\u062a\u0628B");
        var runs = layout.getRuns();
        assertEquals(3, runs.length);
        var rtl = (TextRun) runs[1];
        assertFalse(rtl.isLeftToRight());
        assertEquals(1, rtl.getStart());
        glyphs(rtl, 48, 39, 28);
        assertEquals(2, rtl.getCharOffset(0));
        assertEquals(0, rtl.getCharOffset(2));
        assertEquals(36, rtl.getXAtOffset(0, true));
        assertEquals(0, rtl.getXAtOffset(3, true));
        var trailing = new AtomicBoolean();
        assertEquals(2, rtl.getOffsetAtX(1, trailing));
        assertTrue(trailing.get());
        assertEquals(0, rtl.getOffsetAtX(35, trailing));
        assertFalse(trailing.get());
        assertInstanceOf(TextLayout.CaretGeometry.Split.class, layout.getCaretGeometry(1, true));
    }

    @Test
    void devanagariPreBaseVowelKeepsLogicalCluster() {
        var layout = layout("\u0915\u093f");
        var run = onlyRun(layout);
        glyphs(run, 11, 10);
        assertEquals(0, run.getCharOffset(0));
        assertEquals(0, run.getCharOffset(1));
        assertEquals(0, run.getXAtOffset(1, true));
        assertEquals(2, layout.getHitInfo(23, 1).getInsertionIndex());
    }

    @Test
    void cjkScriptsAndHangulRemainInSourceOrder() {
        var layout = layout("\u4e2d\u65e5\u3042\ud55c");
        int[] glyphs = Arrays.stream(layout.getRuns())
                .flatMapToInt(run -> IntStream.range(0, run.getGlyphCount()).map(run::getGlyphCode)).toArray();
        assertArrayEquals(new int[] { 12, 13, 14, 15 }, glyphs);
        layout.setWrapWidth(100);
        assertEquals(1, layout.getLines().length);
        layout.setWrapWidth(24);
        assertEquals(2, layout.getLines().length);
        assertEquals(2, layout.getLines()[0].getLength());
        layout.setWrapWidth(12);
        assertEquals(4, layout.getLines().length);
        layout.setWrapWidth(100);
        assertEquals(1, layout.getLines().length);
    }

    @Test
    void emojiSequenceIsAtomicEvenOnAnUndersizedLine() {
        var layout = layout(EMOJI);
        var run = onlyRun(layout);
        glyphs(run, 21);
        assertEquals(0, run.getCharOffset(0));
        assertEquals(5, layout.getHitInfo(11, 1).getInsertionIndex());
        layout.setContent(EMOJI + "A", font);
        layout.setWrapWidth(1);
        assertEquals(2, layout.getLines().length);
        assertEquals(5, layout.getLines()[0].getLength());
        assertEquals(5, layout.getLines()[1].getStart());
    }

    @Test
    void tabsAndHardBreaksDoNotEnterTheShaper() {
        var layout = layout("A\tfi\r\nB\n");
        var runs = layout.getRuns();
        assertEquals(7, runs.length);
        assertTrue(((TextRun) runs[1]).isTab());
        assertEquals(0, runs[1].getGlyphCount());
        assertTrue(runs[1].getWidth() > 0);
        glyphs((TextRun) runs[2], 20);
        assertTrue(runs[3].isLinebreak());
        assertEquals(2, ((TextRun) runs[3]).getLength());
        assertEquals(3, layout.getLines().length);
        assertEquals(0, layout.getLines()[2].getLength());
    }

    @Test
    void styleBoundariesSeparateLigaturesAndPreserveOffsets() {
        record Span(String getText) implements TextSpan {
            @Override
            public Object getFont() {
                return font;
            }

            @Override
            public RectBounds getBounds() {
                return null;
            }

            @Override
            public Region getLayoutRootRegion() {
                return null;
            }
        }
        var layout = new PrismTextLayout(0);
        var first = new Span("f");
        var second = new Span("i");
        layout.setContent(new TextSpan[] { first, new Span(""), second });
        var runs = layout.getRuns();
        assertEquals(2, runs.length);
        assertSame(first, runs[0].getTextSpan());
        assertSame(second, runs[1].getTextSpan());
        assertEquals(1, runs[1].getStart());
        glyphs((TextRun) runs[0], 4);
        glyphs((TextRun) runs[1], 5);
    }

    @Test
    void fallbackUsesOneSlotForTheWholeCluster() {
        var fallback = FontFace.parse(MemorySegment.ofArray(ShapingFont.bytes()));
        var fonts = new FontFallbackChain(3, index -> switch (index) {
            case 0 -> new FontEntry(new FontResourceID(1), FontFace.missingGlyphFace());
            case 1 -> new FontEntry(new FontResourceID(2), fallback);
            default -> throw new AssertionError("Unexpected fallback beyond the covering font");
        });
        String text = "A\u0301";
        int slot = RunShaper.slot(fonts, text, 0, text.length(), false);
        assertEquals(1, slot);
        var style = TextStyle.builder(FontFallbackChain.of(fonts.entries().get(slot)), 20).build();
        var shaped = new RunShaper().shape(text, style, TableTag.of("latn"), false);
        assertArrayEquals(new int[] { 0x01000002, 0x01000007 }, shaped.glyphs());
    }
}
