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

package org.glavo.purefx.internal.font.fx;

import com.sun.javafx.font.CompositeFontResource;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.FontStrike;
import com.sun.javafx.font.PGFont;
import com.sun.javafx.scene.text.TextSpan;
import com.sun.javafx.text.GlyphLayout;
import com.sun.javafx.text.GlyphLayoutManager;
import com.sun.javafx.text.PrismTextLayout;
import com.sun.javafx.text.ScriptMapper;
import com.sun.javafx.text.TextRun;
import java.text.Bidi;
import java.util.BitSet;
import java.util.Locale;
import org.glavo.purefx.internal.font.TableTag;
import org.glavo.purefx.internal.font.model.FontResourceID;
import org.glavo.purefx.internal.text.FontEntry;
import org.glavo.purefx.internal.text.FontFallbackChain;
import org.glavo.purefx.internal.text.FontFeature;
import org.glavo.purefx.internal.text.RunShaper;
import org.glavo.purefx.internal.text.TextDirection;
import org.glavo.purefx.internal.text.TextStyle;
import org.glavo.purefx.internal.text.unicode.BidiResolver;
import org.glavo.purefx.internal.text.unicode.BuiltInComplexLineBreakProvider;
import org.glavo.purefx.internal.text.unicode.GraphemeBreaker;
import org.glavo.purefx.internal.text.unicode.LineBreaker;
import org.glavo.purefx.internal.text.unicode.UnicodeProperties;

import static com.sun.javafx.scene.text.TextLayout.*;

/// Splits on visual style, embedding level, physical face and OpenType script.
public final class PureGlyphLayout extends GlyphLayout {
    private static final int DEFAULT_SCRIPT = TableTag.of("DFLT").value();
    private static final String[] FEATURES = {
        "kern", "clig", "dlig", "hlig", "liga", "rlig", "smcp", "frac", "afrc", "zero", "swsh",
        "cswh", "salt", "nalt", "ruby", "ss01", "ss02", "ss03", "ss04", "ss05", "ss06", "ss07"
    };

    private final RunShaper shaper = new RunShaper();

    @Override
    protected BitSet lineBreaks(char[] chars) {
        var stops = new BitSet(chars.length + 1);
        stops.set(0);
        LineBreaker.forEachBreak(new String(chars), BuiltInComplexLineBreakProvider.INSTANCE,
                (offset, _) -> stops.set(offset));
        return stops;
    }

    @Override
    public int breakRuns(PrismTextLayout layout, char[] chars, int flags) {
        String text = new String(chars);
        var direction = switch (layout.getDirection()) {
            case Bidi.DIRECTION_LEFT_TO_RIGHT -> TextDirection.LTR;
            case Bidi.DIRECTION_RIGHT_TO_LEFT -> TextDirection.RTL;
            case Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT ->
                new Bidi(text, Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT).baseIsLeftToRight()
                        ? TextDirection.LTR
                        : TextDirection.RTL;
            default -> TextDirection.AUTO;
        };
        var bidi = BidiResolver.resolve(text, direction);
        if (!bidi.isPureLTR())
            flags |= FLAGS_HAS_BIDI;
        if (bidi.resolvedBaseDirection() == TextDirection.RTL)
            flags |= FLAGS_RTL_BASE;

        TextSpan[] spans = layout.getTextSpans();
        TextSpan span = null;
        int end = 0;
        for (int i = 0; i < (spans == null ? 1 : spans.length); i++) {
            int start = end;
            span = spans == null ? null : spans[i];
            end += span == null ? text.length() : span.getText().length();
            if (end == start)
                continue;
            PGFont font = span == null ? layout.getFont() : (PGFont) span.getFont();
            if (font == null) {
                flags |= FLAGS_HAS_EMBEDDED;
                layout.addTextRun(new TextRun(start, end - start, bidi.levelAt(start), false, 0, span, 0, false));
                continue;
            }
            var fonts = new Faces(font.getFontResource());
            // System fonts without requested features use Prism's nominal advances for simple text.
            boolean shapeFont = font.getFeatures() != 0 || font.getFontResource().isEmbeddedFont();
            boolean complex = false;
            int script = DEFAULT_SCRIPT;
            int slot = -1;
            byte level = 0;
            for (int p = start; p < end;) {
                int cp = Character.codePointAt(chars, p, end);
                int next = Math.min(end, GraphemeBreaker.nextBoundary(text, p));
                byte currentLevel = bidi.levelAt(p);
                boolean delimiter = cp == '\r' || cp == '\n' || cp == '\t';
                if (Character.isIdeographic(cp))
                    flags |= FLAGS_HAS_CJK;
                int tag = UnicodeProperties.openTypeScriptTag(cp).value();
                // Prism chooses a color renderer based on the first glyph in the run.
                boolean emoji = UnicodeProperties.isEmojiPresentation(cp)
                        || UnicodeProperties.isExtendedPictographic(cp)
                        || (next > p + 1 && text.charAt(next - 1) == 0x20e3);
                boolean shape = !delimiter && (shapeFont || emoji || (currentLevel & 1) != 0
                        || ScriptMapper.isComplexCharCode(cp) || next - p > Character.charCount(cp));
                // Simple runs use the composite mapper, including its per-glyph fallback slots.
                int currentSlot = shape ? fonts.slot(text, p, next, (currentLevel & 1) != 0) : 0;
                if (p > start && (delimiter || emoji || level != currentLevel || slot != currentSlot
                        || script != DEFAULT_SCRIPT && tag != DEFAULT_SCRIPT && tag != script)) {
                    layout.addTextRun(new TextRun(start, p - start, level, complex, script, span, slot, false));
                    complex = false;
                    start = p;
                    script = DEFAULT_SCRIPT;
                }
                slot = currentSlot;
                level = currentLevel;
                if (tag != DEFAULT_SCRIPT)
                    script = tag;
                if (shape) {
                    complex = true;
                    flags |= FLAGS_HAS_COMPLEX;
                }
                if (delimiter || emoji) {
                    var run = new TextRun(p, next - p, level, !delimiter, script, span, slot, false);
                    if (cp == '\t') {
                        flags |= FLAGS_HAS_TABS;
                        run.setTab();
                    } else if (delimiter) {
                        run.setLinebreak();
                    }
                    layout.addTextRun(run);
                    start = next;
                    complex = false;
                    script = DEFAULT_SCRIPT;
                }
                p = next;
            }
            if (start < end) {
                layout.addTextRun(new TextRun(start, end - start, level, complex, script, span, slot, false));
            }
        }
        if (text.isEmpty() || text.endsWith("\r") || text.endsWith("\n")) {
            layout.addTextRun(new TextRun(end, 0, (byte) 0, false, 0, span, 0, false));
        }
        return flags | FLAGS_ANALYSIS_VALID;
    }

    private static FontEntry entry(FontResource resource, int slot) {
        var face = resource instanceof CompositeFontResource composite ? composite.getSlotResource(slot) : resource;
        return new FontEntry(new FontResourceID(slot + 1L), ((PureFontFile) face).face());
    }

    private static final class Faces {
        private final FontResource resource;
        private FontFallbackChain chain;

        Faces(FontResource resource) {
            this.resource = resource;
        }

        int slot(String text, int start, int end, boolean rtl) {
            if (!(resource instanceof CompositeFontResource composite))
                return 0;
            int cp = text.codePointAt(start);
            if (start + Character.charCount(cp) == end && !UnicodeProperties.isEmojiPresentation(cp)) {
                return resource.getGlyphMapper().charToGlyph(rtl ? UnicodeProperties.bidiMirror(cp) : cp) >>> 24;
            }
            if (chain == null) {
                chain = new FontFallbackChain(Math.min(composite.getNumSlots(), 255), i -> entry(resource, i));
            }
            return RunShaper.slot(chain, text, start, end, rtl);
        }
    }

    @Override
    public void layout(TextRun run, PGFont font, FontStrike strike, char[] chars) {
        String text = new String(chars, run.getStart(), run.getLength());
        if (text.isEmpty() || !(font.getSize() > 0) || !Float.isFinite(font.getSize())) {
            run.shape(0, new int[0], new float[2], new int[0]);
            return;
        }
        var face = entry(font.getFontResource(), run.getSlot());
        var style = TextStyle.builder(FontFallbackChain.of(face), font.getSize())
                .language(TextStyle.openTypeLanguage(Locale.getDefault()));
        int features = font.getFeatures();
        for (int i = 0; i < FEATURES.length; i++) {
            if ((features & (1 << i)) != 0) {
                style.feature(new FontFeature(TableTag.of(FEATURES[i]), 1));
            }
        }
        TableTag script = run.getScript() == 0 ? UnicodeProperties.openTypeScriptTag(text.codePointAt(0))
                : new TableTag(run.getScript());
        var result = shaper.shape(text, style.build(), script, !run.isLeftToRight());
        run.shape(result.glyphs(), result.positions(), result.indices(), result.advances(), result.carets());
    }

    @Override
    public void dispose() {
        GlyphLayoutManager.dispose(this);
    }
}
