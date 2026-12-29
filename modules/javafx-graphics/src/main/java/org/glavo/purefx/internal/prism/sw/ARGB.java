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

import com.sun.prism.CompositeMode;

/// All components, including alpha, are premultiplied and rounded to nearest.
final class ARGB {
    private ARGB() {}

    static int scale(int color, int alpha) {
        return alpha == 255 ? color : multiply(color, alpha);
    }

    private static int multiply(int color, int alpha) {
        int rb = (color & 0xff00ff) * alpha + 0x800080;
        int ag = (color >>> 8 & 0xff00ff) * alpha + 0x800080;
        rb = (rb + (rb >>> 8 & 0xff00ff)) >>> 8 & 0xff00ff;
        ag = (ag + (ag >>> 8 & 0xff00ff)) & 0xff00ff00;
        return rb | ag;
    }

    static int over(int src, int dst) {
        int a = src >>> 24;
        return a == 255 ? src : src + scale(dst, 255 - a);
    }

    static int over(int src, int dst, int opacity) {
        int scaled = multiply(src, opacity);
        return scaled + multiply(dst, 255 - (scaled >>> 24));
    }

    static int lerp(int a, int b, int weight) {
        int inverse = 256 - weight;
        int rb = ((a & 0xff00ff) * inverse + (b & 0xff00ff) * weight + 0x800080) >>> 8;
        int ag = (a >>> 8 & 0xff00ff) * inverse + (b >>> 8 & 0xff00ff) * weight + 0x800080;
        return (rb & 0xff00ff) | (ag & 0xff00ff00);
    }

    static int blend(CompositeMode mode, int src, int dst, int coverage) {
        return switch (mode) {
            case SRC_OVER -> over(scale(src, coverage), dst);
            case SRC -> coverage == 255 ? src : scale(src, coverage) + scale(dst, 255 - coverage);
            case CLEAR -> scale(dst, 255 - coverage);
            case DST_OUT -> scale(dst, 255 - (scale(src, coverage) >>> 24));
            case ADD -> {
                int c = scale(src, coverage);
                yield Math.min(255, (c >>> 24) + (dst >>> 24)) << 24
                        | Math.min(255, (c >> 16 & 255) + (dst >> 16 & 255)) << 16
                        | Math.min(255, (c >> 8 & 255) + (dst >> 8 & 255)) << 8
                        | Math.min(255, (c & 255) + (dst & 255));
            }
        };
    }
}
