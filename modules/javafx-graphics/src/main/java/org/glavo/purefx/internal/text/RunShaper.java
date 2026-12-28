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

package org.glavo.purefx.internal.text;

import java.util.Arrays;
import org.glavo.purefx.internal.font.TableTag;
import org.glavo.purefx.internal.text.unicode.GraphemeBreaker;

/// Adapts the logical OpenType buffer to a single visual JavaFX run.
public final class RunShaper {
    private final TextShaper shaper = new TextShaper();

    public static int slot(FontFallbackChain fonts, String text, int start, int end, boolean rtl) {
        return (int) fonts.cluster(text, start, end, rtl).id().value() - 1;
    }

    /// Glyph arrays are in visual order. Carets are logical distances indexed by UTF-16
    /// offset, with NaN inside an extended grapheme.
    public record Result(int[] glyphs, float[] positions, int[] indices, float[] advances, float[] carets) {}

    public Result shape(String text, TextStyle style, TableTag script, boolean rtl) {
        var font = style.fonts().entries().getFirst();
        var buffer = shaper.shape(text, 0, text.length(), style, font, script, rtl, WritingMode.HORIZONTAL_TB);
        int slot = ((int) font.id().value() - 1) << 24;
        int count = buffer.size;
        int[] glyphs = new int[count];
        float[] positions = new float[2 * (count + 1)];
        int[] indices = new int[count];
        float[] advances = new float[count];
        float pen = 0;
        for (int i = 0; i < count; i++) {
            int logical = rtl ? count - i - 1 : i;
            glyphs[i] = slot | buffer.glyphIDs[logical];
            indices[i] = buffer.clusters[logical];
            positions[2 * i] = pen + buffer.xOffset[logical];
            positions[2 * i + 1] = buffer.yOffset[logical];
            advances[i] = buffer.advances[logical];
            pen += advances[i];
        }
        positions[2 * count] = pen;
        return new Result(glyphs, positions, indices, advances, caretDistances(text, buffer, pen));
    }

    private static float[] caretDistances(String text, ShapingBuffer buffer, float width) {
        var stops = new float[text.length() + 1];
        Arrays.fill(stops, Float.NaN);
        var state = new GraphemeBreaker.State();
        for (int p = 0; p < text.length();) {
            int cp = text.codePointAt(p);
            if (state.accept(cp))
                stops[p] = 0;
            p += Character.charCount(cp);
        }
        // A ligature can cover multiple graphemes. Marks never create extra stops.
        for (int i = 0; i < buffer.size;) {
            int start = buffer.clusters[i];
            int end = buffer.clusterEnds[i];
            float advance = buffer.advances[i++];
            while (i < buffer.size && buffer.clusters[i] == start) {
                end = Math.max(end, buffer.clusterEnds[i]);
                advance += buffer.advances[i++];
            }
            int count = 0;
            for (int p = start; p < end; p++) {
                if (!Float.isNaN(stops[p]))
                    count++;
            }
            for (int p = start; p < end; p++) {
                if (!Float.isNaN(stops[p]))
                    stops[p] = advance / count;
            }
        }
        float distance = 0;
        for (int p = 0; p < text.length(); p++) {
            float step = stops[p];
            if (Float.isNaN(step))
                continue;
            stops[p] = distance;
            distance += step;
        }
        stops[text.length()] = width;
        return stops;
    }
}
