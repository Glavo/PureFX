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

import com.sun.javafx.font.DisposerRecord;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.FontStrikeDesc;
import com.sun.javafx.font.Glyph;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.font.PrismFontStrike;
import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.Point2D;
import com.sun.javafx.geom.transform.BaseTransform;

public final class PureFontStrike extends PrismFontStrike<PureFontFile> {
    private final int phases;

    public PureFontStrike(PureFontFile font, float size, BaseTransform transform, int aaMode, FontStrikeDesc desc) {
        super(font, size, transform, aaMode, desc);
        double sx = Math.hypot(transform.getMxx(), transform.getMyx());
        double sy = Math.hypot(transform.getMxy(), transform.getMyy());
        drawShapes = size * Math.max(sx, sy) > PrismFontFactory.getFontSizeLimit();
        int mode = PrismFontFactory.getFontFactory().getSubPixelMode();
        phases = (mode & PrismFontFactory.SUB_PIXEL_ON) == 0 ? 1 : getAAMode() == FontResource.AA_LCD ? 3 : 4;
    }

    @Override
    public int getQuantizedPosition(Point2D point) {
        // Keep the integral pen location separate from the coverage phase, including for negative positions.
        double x = Math.floor(point.x);
        int phase = Math.round((float) (point.x - x) * phases);
        point.x = (float) (phase == phases ? x + 1 : x);
        point.y = Math.round(point.y);
        return phase == phases ? 0 : phase;
    }

    @Override
    protected Glyph createGlyph(int glyphCode) {
        return new PureGlyph(this, glyphCode, phases);
    }

    @Override
    protected Path2D createGlyphOutline(int glyphCode) {
        return PureGlyph.outline(getFontResource().face(), glyphCode, getSize());
    }

    @Override
    protected DisposerRecord createDisposer(FontStrikeDesc desc) {
        FontResource resource = getFontResource();
        var strikes = resource.getStrikeMap();
        return () -> strikes.computeIfPresent(desc, (key, ref) -> ref.refersTo(null) ? null : ref);
    }
}
