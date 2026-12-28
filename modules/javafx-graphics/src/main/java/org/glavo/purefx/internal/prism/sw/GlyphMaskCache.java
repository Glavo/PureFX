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

package org.glavo.purefx.internal.prism.sw;

import com.sun.javafx.font.CharToGlyphMapper;
import com.sun.javafx.font.CompositeGlyphMapper;
import com.sun.javafx.font.FontStrike;
import com.sun.javafx.font.Glyph;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.geom.Point2D;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.scene.text.GlyphList;
import com.sun.prism.paint.Color;
import org.glavo.purefx.internal.font.fx.PureGlyph;

import java.util.Arrays;
import java.util.LinkedHashMap;

/// Only color masks can depend on foreground paint or selection.
public final class GlyphMaskCache {
    private static final int MAX_ENTRIES = 2048;
    private static final int MAX_BYTES = 8 << 20;
    private final LinkedHashMap<Key, Mask> entries = new LinkedHashMap<>(64, .75f, true);
    private final Key probe = new Key();
    private final Point2D pen = new Point2D();
    private FontStrike adapted;
    private int retained;

    @FunctionalInterface
    public interface Sink {
        default Color foreground() {
            return Color.BLACK;
        }

        /// Receives a read-only row-major mask. Channels are gray, LCD in display order, or premultiplied BGRA.
        void glyph(int x, int y, int width, int height, byte[] pixels, int channels, Color override);
    }

    private record Mask(int x, int y, int width, int height, byte[] pixels, int channels, Color foreground) {
        private static final Mask EMPTY = new Mask(0, 0, 0, 0, new byte[0], 1, null);
    }

    private static final class Key {
        private FontStrike strike;
        private int code, phase;

        void set(FontStrike strike, int code, int phase) {
            this.strike = strike;
            this.code = code;
            this.phase = phase;
        }

        @Override
        public int hashCode() {
            return (System.identityHashCode(strike) * 31 + code) * 31 + phase;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key k && strike == k.strike && code == k.code && phase == k.phase;
        }
    }

    public void clear() {
        entries.clear();
        retained = 0;
        adapted = null;
    }

    private static boolean matches(FontStrike strike, BaseTransform tx) {
        BaseTransform linear = strike.getTransform();
        return linear.getMxx() == tx.getMxx() && linear.getMxy() == tx.getMxy()
                && linear.getMyx() == tx.getMyx() && linear.getMyy() == tx.getMyy();
    }

    private FontStrike adapt(FontStrike strike, BaseTransform transform) {
        if (matches(strike, transform))
            return strike;
        if (adapted == null || adapted.getFontResource() != strike.getFontResource()
                || adapted.getSize() != strike.getSize() || adapted.getAAMode() != strike.getAAMode()
                || !matches(adapted, transform)) {
            adapted = strike.getFontResource().getStrike(strike.getSize(), transform, strike.getAAMode());
        }
        return adapted;
    }

    public void draw(GlyphList gl, FontStrike strike, float x, float y, Color selectColor,
            int selectStart, int selectEnd, BaseTransform transform, Sink sink) {
        strike = adapt(strike, transform);
        for (int i = 0; i < gl.getGlyphCount(); i++) {
            int code = gl.getGlyphCode(i);
            if ((code & CompositeGlyphMapper.GLYPHMASK) == CharToGlyphMapper.INVISIBLE_GLYPH_ID)
                continue;
            pen.setLocation(x + gl.getPosX(i), y + gl.getPosY(i));
            transform.transform(pen, pen);
            int phase = strike.getQuantizedPosition(pen);
            Color override = null;
            if (selectColor != null) {
                int offset = gl.getCharOffset(i);
                if (selectStart <= offset && offset < selectEnd)
                    override = selectColor;
            }
            Mask mask = get(strike, code, phase, override != null ? override : sink.foreground());
            if (mask == Mask.EMPTY)
                continue;
            sink.glyph(Math.round(pen.x) + mask.x, Math.round(pen.y) + mask.y,
                    mask.width, mask.height, mask.pixels, mask.channels, override);
        }
    }

    private Mask get(FontStrike strike, int code, int phase, Color foreground) {
        probe.set(strike, code, phase);
        Mask hit = entries.get(probe);
        if (hit != null && hit.foreground != null && !hit.foreground.equals(foreground)) {
            entries.remove(probe);
            retained -= hit.pixels.length;
            hit = null;
        }
        probe.strike = null;
        if (hit != null)
            return hit;

        Mask mask = rasterize(strike, code, phase, foreground);
        if (mask.pixels.length <= MAX_BYTES) {
            while (entries.size() >= MAX_ENTRIES || retained + mask.pixels.length > MAX_BYTES) {
                retained -= entries.pollFirstEntry().getValue().pixels.length;
            }
            Key key = new Key();
            key.set(strike, code, phase);
            entries.put(key, mask);
            retained += mask.pixels.length;
        }
        return mask;
    }

    private static Mask rasterize(FontStrike strike, int code, int phase, Color foreground) {
        Glyph glyph = strike.getGlyph(code);
        if (glyph == null)
            return Mask.EMPTY;
        // Pixel bounds belong to the most recently requested phase.
        synchronized (glyph) {
            byte[] pixels = glyph.getPixelData(phase, foreground);
            if (pixels == null || pixels.length == 0)
                return Mask.EMPTY;
            int stride = glyph.getWidth(), height = glyph.getHeight();
            int channels = strike.getFontResource().isColorGlyph(code) ? 4 : glyph.isLCDGlyph() ? 3 : 1;
            if (stride <= 0 || height <= 0 || stride % channels != 0 || (long) stride * height > pixels.length) {
                return Mask.EMPTY;
            }
            if (!(glyph instanceof PureGlyph))
                pixels = Arrays.copyOf(pixels, stride * height);
            return new Mask(glyph.getOriginX(), glyph.getOriginY(), stride / channels, height, pixels, channels,
                    channels == 4 ? foreground : null);
        }
    }

    private static final int[] LINEAR = new int[256];
    private static final byte[] ENCODE = new byte[65536];
    static {
        double contrast = PrismFontFactory.getLCDContrast();
        for (int i = 0; i < LINEAR.length; i++)
            LINEAR[i] = (int) Math.round(65535 * StrictMath.pow(i / 255.0, contrast));
        for (int i = 0; i < ENCODE.length; i++)
            ENCODE[i] = (byte) Math.round(255 * StrictMath.pow(i / 65535.0, 1 / contrast));
    }

    /// Applies per-channel contrast correction over opaque pixels. Translucent backgrounds use scalar coverage.
    public static int blendLCD(int dst, int src, int r, int g, int b) {
        int a = src >>> 24;
        if (a == 0 || (r | g | b) == 0)
            return dst;
        if ((dst >>> 24) != 255) {
            int coverage = (r + g + b + 1) / 3;
            return scale(src, coverage) + scale(dst, 255 - (a * coverage + 127) / 255);
        }
        return 0xff000000 | channel(dst >>> 16 & 255, src >>> 16 & 255, a, r) << 16
                | channel(dst >>> 8 & 255, src >>> 8 & 255, a, g) << 8 | channel(dst & 255, src & 255, a, b);
    }

    private static int channel(int dst, int src, int a, int coverage) {
        if (coverage == 0)
            return dst;
        if (a != 255)
            src = Math.min(255, (src * 255 + a / 2) / a);
        int weight = (a * coverage + 127) / 255;
        int linear = (LINEAR[dst] * (255 - weight) + LINEAR[src] * weight + 127) / 255;
        return ENCODE[linear] & 255;
    }

    private static int scale(int color, int weight) {
        int rb = (color & 0x00ff00ff) * weight + 0x00800080;
        int ag = (color >>> 8 & 0x00ff00ff) * weight + 0x00800080;
        rb += rb >>> 8 & 0x00ff00ff;
        ag += ag >>> 8 & 0x00ff00ff;
        return rb >>> 8 & 0x00ff00ff | ag & 0xff00ff00;
    }
}
