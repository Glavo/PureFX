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

import com.sun.javafx.font.CharToGlyphMapper;
import com.sun.javafx.font.FontStrikeDesc;
import com.sun.javafx.font.PrismFontFile;
import com.sun.javafx.geom.transform.BaseTransform;
import org.glavo.purefx.internal.font.FontFace;
import org.glavo.purefx.internal.font.FontMetrics;
import org.glavo.purefx.internal.font.TableTag;

import java.util.concurrent.atomic.AtomicLong;

import static org.glavo.purefx.internal.font.internal.Bytes.*;

public final class PureFontFile extends PrismFontFile {
    private static final AtomicLong NEXT_ID = new AtomicLong();
    private final FontFace face;
    private final CharToGlyphMapper mapper = new CharToGlyphMapper() {
        @Override
        public int getGlyphCode(int code) {
            if (code == '\t' || code == '\n' || code == '\r' || code >= 0x200c && code <= 0x200f
                    || code >= 0x2028 && code <= 0x202e || code >= 0x2066 && code <= 0x206f) {
                return INVISIBLE_GLYPH_ID;
            }
            return Character.isValidCodePoint(code) ? face.glyphID(code) : MISSING_GLYPH;
        }
    };

    public PureFontFile(FontFace face) {
        this(face, null, 1, true, false);
    }

    PureFontFile(FontFace face, String file, int count, boolean embedded, boolean registered) {
        String family = name(face.familyName(), "Unknown");
        boolean bold = face.style().weightClass() >= 700;
        boolean italic = face.style().italic() || face.style().oblique();
        String style = name(face.subfamilyName(),
                bold ? (italic ? "Bold Italic" : "Bold") : italic ? "Italic" : "Regular");
        String full = name(face.fullName(), family + " " + style);
        FontMetrics m = face.metrics();
        super(file == null ? "memory:" + NEXT_ID.incrementAndGet() : file, face.faceIndex(), count, embedded,
                registered, family, style, full, name(face.postScriptName(), full), bold, italic, face.glyphCount(),
                face.hasCFFOutlines(), face.unitsPerEm(), -m.ascent(), -m.descent(), m.lineGap(), styleMetrics(face));
        this.face = face;
    }

    private static String name(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static float letterHeight(FontFace face, char letter, float fallback) {
        int glyph = face.glyphID(letter);
        if (glyph != 0) {
            float height = PureGlyph.bounds(face, glyph, face.unitsPerEm()).getHeight();
            if (height > 0)
                return height / face.unitsPerEm();
        }
        return fallback;
    }

    private static float[] styleMetrics(FontFace face) {
        FontMetrics m = face.metrics();
        float em = face.unitsPerEm();
        var os2 = face.tableData(TableTag.OS2);
        boolean typo = os2 != null && os2.byteSize() >= 74 && s16(os2, 68) > 0;
        // PrismMetrics uses a downward y axis and stores style measurements in ems.
        return new float[] {
            m.xHeight() > 0 ? m.xHeight() / em : letterHeight(face, 'x', 0.5f),
            m.capHeight() > 0 ? m.capHeight() / em : letterHeight(face, 'H', 0.7f),
            -(typo ? s16(os2, 68) : m.ascent()) / em,
            -(typo ? s16(os2, 70) : m.descent()) / em,
            (typo ? s16(os2, 72) : m.lineGap()) / em,
            m.strikeoutSize() > 0 ? m.strikeoutSize() / em : 0.05f,
            -m.strikeoutPosition() / em,
            m.underlineThickness() > 0 ? m.underlineThickness() / em : 0.05f,
            -m.underlinePosition() / em
        };
    }

    public FontFace face() {
        return face;
    }

    @Override
    public short getIndexToLocFormat() {
        return face.indexToLocFormat();
    }

    @Override
    public int getNumHMetrics() {
        return face.numHMetrics();
    }

    @Override
    public CharToGlyphMapper getGlyphMapper() {
        return mapper;
    }

    @Override
    public float getAdvance(int code, float size) {
        return code >= 0 && code < face.glyphCount() && size > 0 && Float.isFinite(size)
                ? face.scaledHorizontalAdvance(code, size)
                : 0;
    }

    @Override
    public boolean isColorGlyph(int code) {
        return face.hasColorTables() && code >= 0 && code < face.glyphCount() && face.hasColorArtwork(code);
    }

    @Override
    protected int[] createGlyphBoundingBox(int code) {
        if (code >= 0 && code < face.glyphCount()) {
            int[] simple = face.simpleGlyphBoundingBox(code);
            if (simple != null)
                return simple;
        }
        var b = PureGlyph.bounds(face, code, face.unitsPerEm());
        return new int[] { (int) Math.floor(b.getMinX()), (int) Math.floor(-b.getMaxY()),
            (int) Math.ceil(b.getMaxX()), (int) Math.ceil(-b.getMinY()) };
    }

    @Override
    protected PureFontStrike createStrike(float size, BaseTransform transform, int aaMode, FontStrikeDesc desc) {
        return new PureFontStrike(this, size, transform, aaMode, desc);
    }
}
