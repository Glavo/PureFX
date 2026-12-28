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

import org.glavo.purefx.internal.font.color.COLRColorLine;
import org.glavo.purefx.internal.font.color.COLRCompositeMode;
import org.glavo.purefx.internal.font.color.COLRExtend;
import org.glavo.purefx.internal.geom.Color;

import java.util.function.DoubleBinaryOperator;

/// Paints and composites premultiplied sRGB in packed ARGB order.
@FunctionalInterface
interface COLRPaint {
    int sample(float x, float y);

    static int pack(Color color) {
        return Integer.rotateRight(color.toPremultipliedRGBA8(), 8);
    }

    static COLRPaint gradient(COLRColorLine stops, COLRExtend extend, DoubleBinaryOperator position) {
        int n = stops.stopCount();
        if (n == 0)
            return (x, y) -> 0;
        float[] offsets = new float[n];
        int[] colors = new int[n];
        for (int i = 0; i < n; i++) {
            offsets[i] = stops.stopOffset(i);
            colors[i] = pack(stops.stopColor(i));
            if (i > 0 && offsets[i] < offsets[i - 1])
                offsets[i] = offsets[i - 1];
        }
        double first = offsets[0], last = offsets[n - 1], range = last - first;
        return (x, y) -> {
            double t = position.applyAsDouble(x, y);
            if (!Double.isFinite(t))
                return 0;
            if (range > 0 && extend != COLRExtend.PAD) {
                double u = (t - first) / range;
                double period = Math.floor(u);
                u -= period;
                if (extend == COLRExtend.REFLECT && ((long) period & 1) != 0)
                    u = 1 - u;
                t = first + range * u;
            }
            if (t < first)
                return colors[0];
            if (t >= last)
                return colors[n - 1];
            int lo = 0, hi = n - 1;
            while (lo + 1 < hi) {
                int mid = (lo + hi) >>> 1;
                if (offsets[mid] <= t)
                    lo = mid;
                else
                    hi = mid;
            }
            int weight = (int) Math.round(255 * (t - offsets[lo]) / (offsets[hi] - offsets[lo]));
            return scale(colors[lo], 255 - weight) + scale(colors[hi], weight);
        };
    }

    static int scale(int argb, int weight) {
        if (weight == 255)
            return argb;
        if (weight == 0)
            return 0;
        int rb = (argb & 0x00ff00ff) * weight + 0x00800080;
        int ag = (argb >>> 8 & 0x00ff00ff) * weight + 0x00800080;
        rb += rb >>> 8 & 0x00ff00ff;
        ag += ag >>> 8 & 0x00ff00ff;
        return (rb >>> 8 & 0x00ff00ff) | (ag & 0xff00ff00);
    }

    static int over(int src, int dst) {
        return src + scale(dst, 255 - (src >>> 24));
    }

    static int blend(COLRCompositeMode mode, int src, int dst) {
        int a = src >>> 24, b = dst >>> 24;
        return switch (mode) {
            case CLEAR -> 0;
            case SRC -> src;
            case DEST -> dst;
            case SRC_OVER -> over(src, dst);
            case DEST_OVER -> over(dst, src);
            case SRC_IN -> scale(src, b);
            case DEST_IN -> scale(dst, a);
            case SRC_OUT -> scale(src, 255 - b);
            case DEST_OUT -> scale(dst, 255 - a);
            case SRC_ATOP -> scale(src, b) + scale(dst, 255 - a);
            case DEST_ATOP -> scale(dst, a) + scale(src, 255 - b);
            case XOR -> scale(src, 255 - b) + scale(dst, 255 - a);
            case PLUS -> {
                int out = 0;
                for (int i = 0; i < 32; i += 8)
                    out |= Math.min(255, (src >>> i & 255) + (dst >>> i & 255)) << i;
                yield out;
            }
            default -> mix(mode, src, dst, a, b);
        };
    }

    private static int mix(COLRCompositeMode mode, int src, int dst, int a, int b) {
        if (a == 0)
            return dst;
        if (b == 0)
            return src;
        int alpha = a + b - (a * b + 127) / 255;
        int result = alpha << 24;
        int hsl = switch (mode) {
            case HSL_HUE, HSL_SATURATION, HSL_COLOR, HSL_LUMINOSITY -> hsl(mode, src, dst);
            default -> 0;
        };
        for (int i = 0; i < 24; i += 8) {
            int sc = src >>> i & 255, dc = dst >>> i & 255;
            double s = (double) sc / a, d = (double) dc / b;
            double f = switch (mode) {
                case SCREEN -> s + d - s * d;
                case OVERLAY -> hardLight(d, s);
                case DARKEN -> Math.min(s, d);
                case LIGHTEN -> Math.max(s, d);
                case COLOR_DODGE -> d == 0 ? 0 : s == 1 ? 1 : Math.min(1, d / (1 - s));
                case COLOR_BURN -> d == 1 ? 1 : s == 0 ? 0 : 1 - Math.min(1, (1 - d) / s);
                case HARD_LIGHT -> hardLight(s, d);
                case SOFT_LIGHT -> s <= .5 ? d - (1 - 2 * s) * d * (1 - d)
                        : d + (2 * s - 1) * ((d <= .25 ? ((16 * d - 12) * d + 4) * d : Math.sqrt(d)) - d);
                case DIFFERENCE -> Math.abs(d - s);
                case EXCLUSION -> s + d - 2 * s * d;
                case MULTIPLY -> s * d;
                default -> (hsl >>> i & 255) / 255.0;
            };
            double c = (sc * (255 - b) + dc * (255 - a) + a * b * f) / 255;
            result |= Math.clamp(Math.round(c), 0, alpha) << i;
        }
        return result;
    }

    private static double hardLight(double s, double d) {
        return s <= .5 ? 2 * s * d : 1 - 2 * (1 - s) * (1 - d);
    }

    private static double lum(int color) {
        return (.3 * (color >>> 16 & 255) + .59 * (color >>> 8 & 255) + .11 * (color & 255)) / (color >>> 24);
    }

    private static int range(int color) {
        int r = color >>> 16 & 255, g = color >>> 8 & 255, b = color & 255;
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
    }

    private static int hsl(COLRCompositeMode mode, int src, int dst) {
        int hue = mode == COLRCompositeMode.HSL_HUE || mode == COLRCompositeMode.HSL_COLOR ? src : dst;
        int sat = mode == COLRCompositeMode.HSL_HUE || mode == COLRCompositeMode.HSL_LUMINOSITY ? dst : src;
        double luminance = lum(mode == COLRCompositeMode.HSL_LUMINOSITY ? src : dst);
        int spread = range(hue);
        double scale = spread == 0 ? 0 : range(sat) / (double) (sat >>> 24) / spread;
        double origin = lum(hue) * (hue >>> 24);
        int min = Math.min(hue & 255, Math.min(hue >>> 8 & 255, hue >>> 16 & 255));
        // Clip all channels by the same factor to preserve hue and luminance.
        if (min < origin)
            scale = Math.min(scale, luminance / (origin - min));
        if (min + spread > origin)
            scale = Math.min(scale, (1 - luminance) / (min + spread - origin));
        int result = 0;
        for (int i = 0; i < 24; i += 8) {
            double c = luminance + scale * ((hue >>> i & 255) - origin);
            result |= Math.clamp(Math.round(c * 255), 0, 255) << i;
        }
        return result;
    }
}
