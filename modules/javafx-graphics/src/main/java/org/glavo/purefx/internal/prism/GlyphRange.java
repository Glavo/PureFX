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

package org.glavo.purefx.internal.prism;

import com.sun.javafx.geom.Point2D;
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.scene.text.GlyphList;
import com.sun.javafx.scene.text.TextSpan;

import java.util.concurrent.atomic.AtomicBoolean;

/// A rendering view of adjacent glyphs. Positions, paint bounds and selection offsets
/// remain relative to the original shaped run.
public record GlyphRange(GlyphList run, int from, int to) implements GlyphList {
    @Override
    public int getGlyphCount() {
        return to - from;
    }

    @Override
    public int getGlyphCode(int index) {
        return run.getGlyphCode(from + index);
    }

    @Override
    public float getPosX(int index) {
        return run.getPosX(from + index);
    }

    @Override
    public float getPosY(int index) {
        return run.getPosY(from + index);
    }

    @Override
    public int getCharOffset(int index) {
        return run.getCharOffset(from + index);
    }

    @Override
    public float getWidth() {
        return run.getWidth();
    }

    @Override
    public float getHeight() {
        return run.getHeight();
    }

    @Override
    public RectBounds getLineBounds() {
        return run.getLineBounds();
    }

    @Override
    public Point2D getLocation() {
        return run.getLocation();
    }

    @Override
    public boolean isComplex() {
        return run.isComplex();
    }

    @Override
    public TextSpan getTextSpan() {
        return run.getTextSpan();
    }

    @Override
    public boolean isLinebreak() {
        return run.isLinebreak();
    }

    @Override
    public int getStart() {
        return run.getStart();
    }

    @Override
    public int getOffsetAtX(float x, AtomicBoolean trailing) {
        return run.getOffsetAtX(x, trailing);
    }
}
