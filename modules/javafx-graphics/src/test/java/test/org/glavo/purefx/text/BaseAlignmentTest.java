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

import org.glavo.purefx.internal.font.model.FontResourceID;
import org.glavo.purefx.internal.font.BaselineTag;
import org.glavo.purefx.internal.text.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static test.org.glavo.purefx.text.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

/// Script-specific origins share a reference across runs and columns.
@NotNullByDefault
final class BaseAlignmentTest {
    /// Three scripts with distinct default indices and common coordinates.
    private static TextStyle mixed() {
        var scripts = cat(words(3), ints(0x64657661), words(20), ints(0x68616e69), words(54), ints(0x6c61746e),
                words(88));
        var axis = cat(words(4, 22, 4), ints(BaselineTag.HANGING.value(), BaselineTag.IDEOGRAPHIC.value(),
                BaselineTag.IDEO_TOP.value(), BaselineTag.ROMAN.value()), scripts, values(0), values(1), values(3));
        var face = new TestFontBuilder().table("BASE", cat(words(1, 0, 8, 8), axis)).build();
        return TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceID(1), face)), 20).build();
    }

    /// Four design coordinates followed by no language overrides.
    private static byte[] values(int index) {
        return words(6, 0, 0, index, 4, 12, 16, 20, 24, 1, 700, 1, -150, 1, 850, 1, 0);
    }

    /// Withers preserve the baseline choice.
    private static TextLayoutResult layout(String text, TextStyle style, TextBaseline baseline, WritingMode mode) {
        var limits = new TextLayoutConstraints(500, mode, TextDirection.LTR, TextAlign.START, 1, 4)
                .withBaseline(baseline).withMaxLines(2).withHyphens(Hyphens.NONE);
        assertEquals(baseline, limits.baseline());
        return new TextLayoutEngine().layout(TextParagraph.of(text, style), limits);
    }

    /// Moving the reference redistributes ascent and descent without clipping the extreme scripts.
    @Test
    void scripts() {
        for (var baseline : TextBaseline.values()) {
            var line = layout("A\u4e2d\u0915", mixed(), baseline, WritingMode.HORIZONTAL_TB);
            float expected = switch (baseline) {
                case IDEOGRAPHIC -> -3;
                case HANGING -> 14;
                case CENTRAL -> 7;
                case MATHEMATICAL -> mixed().fonts().entries().getFirst().face().metrics().xHeight() * .01f;
                default -> 0;
            };
            assertEquals(3, line.positionedGlyphRuns().size());
            float y = line.firstBaseline() + expected;
            assertEquals(y, line.positionedGlyphRuns().get(0).y(), .001);
            assertEquals(y + 3, line.positionedGlyphRuns().get(1).y(), .001);
            assertEquals(y - 14, line.positionedGlyphRuns().get(2).y(), .001);
            assertTrue(line.extent().height() >= 37);
        }
    }

    /// The vertical coordinate grows to the right and metric-only defaults retain their origins.
    @Test
    void columnsAndFallback() {
        var col = layout("\u4e2d", mixed(), TextBaseline.CENTRAL, WritingMode.VERTICAL_RL);
        assertEquals(-10, col.positionedGlyphRuns().getFirst().x() - col.firstBaseline(), .001);
        var row = layout("A", style(), TextBaseline.HANGING, WritingMode.HORIZONTAL_TB);
        assertEquals(12.8, row.glyphRuns().getFirst().yOffset(0) - row.firstBaseline(), .001);
    }
}
