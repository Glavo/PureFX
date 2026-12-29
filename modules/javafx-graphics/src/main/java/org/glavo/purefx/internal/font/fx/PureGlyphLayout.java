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
    private static final int LATIN_SCRIPT = TableTag.of("latn").value();
    private static final String[] FEATURES = {
        "kern", "clig", "dlig", "hlig", "liga", "rlig", "smcp", "frac", "afrc", "zero", "swsh",
        "cswh", "salt", "nalt", "ruby", "ss01", "ss02", "ss03", "ss04", "ss05", "ss06", "ss07"
    };
    private static final TableTag[] FEATURE_TAGS = new TableTag[FEATURES.length];
    static {
        for (int i = 0; i < FEATURES.length; i++)
            FEATURE_TAGS[i] = TableTag.of(FEATURES[i]);
    }
    private static final java.util.WeakHashMap<CompositeFontResource, CachedChain> CHAIN_CACHE =
            new java.util.WeakHashMap<>();

    private static final class CachedChain {
        final FontFallbackChain chain;
        final java.util.HashMap<Long, Integer> slotByKey = new java.util.HashMap<>();
        final java.util.HashMap<String, Integer> slotByCluster = new java.util.HashMap<>();

        CachedChain(CompositeFontResource composite) {
            this.chain = new FontFallbackChain(Math.min(composite.getNumSlots(), 255), i -> entry(composite, i));
        }

        synchronized int resolveSingle(String text, int start, int end, boolean rtl) {
            int cp = text.codePointAt(start);
            long key = ((long) cp << 1) | (rtl ? 1L : 0L);
            Integer cached = slotByKey.get(key);
            if (cached != null)
                return cached;
            int slot = RunShaper.slot(chain, text, start, end, rtl);
            if (slotByKey.size() >= 1024)
                slotByKey.clear();
            slotByKey.put(key, slot);
            return slot;
        }

        synchronized int resolveCluster(String text, int start, int end, boolean rtl) {
            String key = (rtl ? "\u0001" : "\u0000") + text.substring(start, end);
            Integer cached = slotByCluster.get(key);
            if (cached != null)
                return cached;
            int slot = RunShaper.slot(chain, text, start, end, rtl);
            if (slotByCluster.size() >= 512)
                slotByCluster.clear();
            slotByCluster.put(key, slot);
            return slot;
        }
    }

    private static CachedChain cachedChain(CompositeFontResource composite) {
        synchronized (CHAIN_CACHE) {
            return CHAIN_CACHE.computeIfAbsent(composite, CachedChain::new);
        }
    }

    private final RunShaper shaper = new RunShaper();
    private final GraphemeBreaker.State graphemeState = new GraphemeBreaker.State();

    private static boolean isSimpleAsciiLtr(char[] chars, int layoutDirection, TextSpan[] spans, PGFont font) {
        if (spans != null || font == null)
            return false;
        if (layoutDirection == Bidi.DIRECTION_RIGHT_TO_LEFT
                || layoutDirection == Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT)
            return false;
        return font.getFeatures() == 0 && !font.getFontResource().isEmbeddedFont();
    }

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
        TextSpan[] spans = layout.getTextSpans();
        int layoutDir = layout.getDirection();
        PGFont rootFont = spans == null ? layout.getFont() : null;
        if (chars.length > 0 && isSimpleAsciiLtr(chars, layoutDir, spans, rootFont)) {
            boolean ascii = true;
            boolean hasLatin = false;
            for (int i = 0; i < chars.length; i++) {
                char c = chars[i];
                if (c >= 0x80 || c == '\r' || c == '\n' || c == '\t') {
                    ascii = false;
                    break;
                }
                if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z'))
                    hasLatin = true;
            }
            if (ascii) {
                layout.addTextRun(new TextRun(0, chars.length, (byte) 0, false,
                        hasLatin ? LATIN_SCRIPT : DEFAULT_SCRIPT, null, 0, false));
                return flags | FLAGS_ANALYSIS_VALID;
            }
        }
        String text = new String(chars);
        var direction = switch (layoutDir) {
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
            graphemeState.reset();
            graphemeState.accept(Character.codePointAt(chars, start, end));
            for (int p = start; p < end;) {
                int cp = Character.codePointAt(chars, p, end);
                int next = p + Character.charCount(cp);
                while (next < end) {
                    int nextCp = Character.codePointAt(chars, next, end);
                    if (graphemeState.accept(nextCp))
                        break;
                    next += Character.charCount(nextCp);
                }
                byte currentLevel = bidi.levelAt(p);
                boolean delimiter = cp == '\r' || cp == '\n' || cp == '\t';
                if (Character.isIdeographic(cp))
                    flags |= FLAGS_HAS_CJK;
                int tag = UnicodeProperties.openTypeScriptTag(cp).value();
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
        private CachedChain chain;

        Faces(FontResource resource) {
            this.resource = resource;
        }

        int slot(String text, int start, int end, boolean rtl) {
            if (!(resource instanceof CompositeFontResource composite))
                return 0;
            int cp = text.codePointAt(start);
            boolean single = start + Character.charCount(cp) == end;
            if (single && !UnicodeProperties.isEmojiPresentation(cp)) {
                return resource.getGlyphMapper().charToGlyph(rtl ? UnicodeProperties.bidiMirror(cp) : cp) >>> 24;
            }
            if (chain == null)
                chain = cachedChain(composite);
            return single
                    ? chain.resolveSingle(text, start, end, rtl)
                    : chain.resolveCluster(text, start, end, rtl);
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
        for (int i = 0; i < FEATURE_TAGS.length; i++) {
            if ((features & (1 << i)) != 0) {
                style.feature(new FontFeature(FEATURE_TAGS[i], 1));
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
