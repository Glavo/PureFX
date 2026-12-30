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

import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.BasicStroke;
import com.sun.prism.CompositeMode;
import java.util.Arrays;

import static org.glavo.purefx.internal.prism.sw.TileBins.CAPACITY;

/// A render target owns its commands. A batch never retains unlocked texture wrappers.
final class RasterCommands implements SWContext.Batch, PureRasterWorkers.Task {
    private static final int RECT = 0, ROUND = 1, PATH = 2, GLYPH = 3;

    private final SWRTTexture target;
    private final SWContext context;
    private final int stride;
    private int[] pixels;
    int size;
    final int[] left = new int[CAPACITY], top = new int[CAPACITY], right = new int[CAPACITY],
            bottom = new int[CAPACITY];
    private final int[] kind = new int[CAPACITY], channels = new int[CAPACITY], alpha = new int[CAPACITY];
    private final boolean[] antialias = new boolean[CAPACITY], aligned = new boolean[CAPACITY];
    private final double[] x0 = new double[CAPACITY], y0 = new double[CAPACITY];
    private final double[] x1 = new double[CAPACITY], y1 = new double[CAPACITY];
    private final double[] rx = new double[CAPACITY], ry = new double[CAPACITY], inset = new double[CAPACITY];
    private final CompositeMode[] modes = new CompositeMode[CAPACITY];
    private final RasterPaint[] paints = new RasterPaint[CAPACITY];
    private final PathCoverageCache.Coverage[] paths = new PathCoverageCache.Coverage[CAPACITY];
    private PathCoverageCache.Job[] pending;
    private int pendingCount;
    private final PureRasterWorkers.Task rasterizePath = this::rasterizePath;
    private final byte[][] glyphs = new byte[CAPACITY][];

    RasterCommands(SWRTTexture target) {
        this.target = target;
        context = target.factory.context;
        stride = target.getPhysicalWidth();
    }

    private int add(int type, Rectangle clip, int l, int t, int r, int b, CompositeMode mode, boolean aa) {
        l = Math.max(l, clip.x);
        t = Math.max(t, clip.y);
        r = Math.min(r, clip.x + clip.width);
        b = Math.min(b, clip.y + clip.height);
        if (l >= r || t >= b)
            return -1;
        context.activate(this);
        if (size == CAPACITY)
            flush();
        if (size == 0)
            pixels = (int[]) target.data();
        int i = size++;
        if (type != PATH)
            target.damage.add(l, t, r, b);
        left[i] = l;
        top[i] = t;
        right[i] = r;
        bottom[i] = b;
        kind[i] = type;
        modes[i] = mode;
        antialias[i] = aa;
        if (paints[i] == null)
            paints[i] = new RasterPaint();
        return i;
    }

    RasterPaint rect(Rectangle clip, CompositeMode mode, boolean aa, double l, double t, double r, double b,
            double radiusX, double radiusY, double stroke) {
        if (!(l < r && t < b))
            return null;
        int type = radiusX > 0 && radiusY > 0 || stroke > 0 ? ROUND : RECT;
        int i = add(type, clip, (int) Math.floor(l), (int) Math.floor(t), (int) Math.ceil(r), (int) Math.ceil(b), mode,
                aa);
        if (i < 0)
            return null;
        x0[i] = l;
        y0[i] = t;
        x1[i] = r;
        y1[i] = b;
        rx[i] = Math.min((r - l) * .5, radiusX);
        ry[i] = Math.min((b - t) * .5, radiusY);
        inset[i] = stroke;
        aligned[i] = l == (int) l && t == (int) t && r == (int) r && b == (int) b;
        return paints[i];
    }

    RasterPaint path(Rectangle clip, CompositeMode mode, PathCoverageCache.Coverage coverage) {
        return path(clip, mode, coverage, 0, 0);
    }

    private RasterPaint path(Rectangle clip, CompositeMode mode, PathCoverageCache.Coverage coverage, int dx, int dy) {
        if (coverage == null)
            return null;
        int i = add(PATH, clip, coverage.left + dx, coverage.top + dy, coverage.right + dx, coverage.bottom + dy,
                mode, true);
        if (i < 0)
            return null;
        x0[i] = dx;
        y0[i] = dy;
        paths[i] = coverage;
        target.damage.add(left[i], top[i], right[i], bottom[i]);
        return paints[i];
    }

    RasterPaint path(Rectangle clip, CompositeMode mode, Path2D shape, BasicStroke stroke, BaseTransform tx, boolean aa) {
        int height = target.getPhysicalHeight();
        var job = context.paths.prepare(shape, stroke, tx, stride, height, aa);
        if (job == null)
            return null;
        if (job.coverage != null)
            return path(clip, mode, job.coverage, job.dx, job.dy);
        int i = add(PATH, clip, 0, 0, stride, height, mode, true);
        if (i < 0)
            return null;
        if (pending == null)
            pending = new PathCoverageCache.Job[CAPACITY];
        job.command = i;
        for (int n = pendingCount - 1; n >= 0; n--) {
            if (pending[n].share(job))
                return paints[i];
        }
        pending[pendingCount++] = job;
        return paints[i];
    }

    private void rasterizePath(int index) {
        context.paths.rasterize(pending[index]);
    }

    private void preparePaths() {
        PureRasterWorkers.run(pendingCount, rasterizePath);
        for (int n = 0; n < pendingCount; n++) {
            var job = pending[n];
            var coverage = job.coverage;
            context.paths.publish(job);
            for (; job != null; job = job.next)
                setCoverage(job.command, coverage, job.dx, job.dy);
        }
    }

    private void setCoverage(int i, PathCoverageCache.Coverage coverage, int dx, int dy) {
        if (coverage != null) {
            left[i] = Math.max(left[i], coverage.left + dx);
            top[i] = Math.max(top[i], coverage.top + dy);
            right[i] = Math.min(right[i], coverage.right + dx);
            bottom[i] = Math.min(bottom[i], coverage.bottom + dy);
            if (left[i] < right[i] && top[i] < bottom[i]) {
                x0[i] = dx;
                y0[i] = dy;
                paths[i] = coverage;
                target.damage.add(left[i], top[i], right[i], bottom[i]);
                return;
            }
        }
        right[i] = left[i];
    }

    RasterPaint glyph(Rectangle clip, CompositeMode mode, int x, int y, int w, int h, byte[] mask, int count,
            int opacity) {
        int i = add(GLYPH, clip, x, y, x + w, y + h, mode, true);
        if (i < 0)
            return null;
        x0[i] = x;
        y0[i] = y;
        x1[i] = x + w;
        glyphs[i] = mask;
        channels[i] = count;
        alpha[i] = opacity;
        return paints[i];
    }

    @Override
    public void flush() {
        if (size == 0)
            return;
        try {
            if (pendingCount != 0)
                preparePaths();
            // Clear a contiguous strip without binning it or waking the tile workers.
            if (size == 1 && left[0] == 0 && right[0] == stride && paints[0].solid() && replaces(0)) {
                Arrays.fill(pixels, top[0] * stride, bottom[0] * stride,
                        modes[0] == CompositeMode.CLEAR ? 0 : paints[0].color);
            } else if (size == 1 && kind[0] == RECT && aligned[0]) {
                // Keep long scanlines intact when there is no command overlap to resolve.
                int rows = bottom[0] - top[0];
                int area = (right[0] - left[0]) * rows;
                if (area < TileBins.PARALLEL_TILES * TileBins.SIZE * TileBins.SIZE || PureRasterWorkers.lanes() == 1) {
                    render(0, left[0], top[0], right[0], bottom[0]);
                } else {
                    PureRasterWorkers.run(Math.ceilDiv(rows, TileBins.SIZE), this);
                }
            } else {
                context.bins.render(this, stride, target.getPhysicalHeight());
            }
        } finally {
            if (pendingCount != 0) {
                Arrays.fill(pending, 0, pendingCount, null);
                pendingCount = 0;
            }
            for (int i = 0; i < size; i++) {
                paints[i].release();
                paths[i] = null;
                glyphs[i] = null;
            }
            pixels = null;
            size = 0;
        }
    }

    @Override
    public void run(int index) {
        int y = top[0] + index * TileBins.SIZE;
        render(0, left[0], y, right[0], Math.min(y + TileBins.SIZE, bottom[0]));
    }

    boolean replaces(int i) {
        if (kind[i] != RECT || !aligned[i])
            return false;
        return modes[i] == CompositeMode.SRC || modes[i] == CompositeMode.CLEAR ||
                modes[i] == CompositeMode.SRC_OVER && paints[i].solid() && paints[i].color >>> 24 == 255;
    }

    private boolean coversTile(int i, int l, int t, int r, int b) {
        if (kind[i] == RECT && aligned[i]) {
            return true;
        }
        if (kind[i] != ROUND || inset[i] > 0 || l < x0[i] || r > x1[i] || t < y0[i] || b > y1[i]) {
            return false;
        }
        // The two central strips cannot intersect any rounded corner.
        return (l >= x0[i] + rx[i] && r <= x1[i] - rx[i])
                || (t >= y0[i] + ry[i] && b <= y1[i] - ry[i]);
    }

    void render(int i, int l, int t, int r, int b) {
        RasterPaint paint = paints[i];
        CompositeMode mode = modes[i];
        if (coversTile(i, l, t, r, b)) {
            if (paint.solid() && (mode == CompositeMode.SRC_OVER || mode == CompositeMode.SRC
                    || mode == CompositeMode.CLEAR)) {
                int c = mode == CompositeMode.CLEAR ? 0 : paint.color;
                if (mode == CompositeMode.SRC_OVER && c >>> 24 != 255) {
                    if (c == 0)
                        return;
                    for (int y = t; y < b; y++) {
                        fillOver(pixels, y * stride + l, r - l, c);
                    }
                } else {
                    for (int y = t; y < b; y++)
                        Arrays.fill(pixels, y * stride + l, y * stride + r, c);
                }
                return;
            }
            if (paint.opaqueGradient() && (mode == CompositeMode.SRC_OVER || mode == CompositeMode.SRC)) {
                paint.fillGradient(pixels, stride, l, t, r, b);
                return;
            }
            int opacity = paint.copyAlpha();
            if (opacity >= 0 && (mode == CompositeMode.SRC || mode == CompositeMode.SRC_OVER)) {
                if (opacity == 0 && mode == CompositeMode.SRC_OVER)
                    return;
                var src = paint.texture;
                int sx = src.offsetX, sy = src.offsetY;
                if (l + sx >= 0 && t + sy >= 0 && r + sx <= src.width && b + sy <= src.height) {
                    for (int y = t; y < b; y++) {
                        int pos = (y + sy) * src.stride + l + sx;
                        int dest = y * stride + l;
                        drawRow(src.pixels, pos, pixels, dest, r - l, mode, opacity);
                    }
                    return;
                }
            }
        }
        if (kind[i] == PATH) {
            paths[i].render(pixels, stride, l, t, r, b, (int) x0[i], (int) y0[i], paint, mode);
            return;
        }
        for (int y = t; y < b; y++) {
            int pos = y * stride + l;
            for (int x = l; x < r; x++, pos++) {
                int coverage = 255;
                if (kind[i] == GLYPH) {
                    int count = channels[i];
                    int off = ((y - (int) y0[i]) * (int) (x1[i] - x0[i]) + x - (int) x0[i]) * count;
                    byte[] mask = glyphs[i];
                    coverage = mask[off] & 255;
                    if (count == 4) {
                        int color = coverage | (mask[off + 1] & 255) << 8 | (mask[off + 2] & 255) << 16
                                | mask[off + 3] << 24;
                        if (color != 0)
                            pixels[pos] = ARGB.blend(mode, ARGB.scale(color, alpha[i]), pixels[pos], 255);
                        continue;
                    }
                    if (count == 3) {
                        int g = mask[off + 1] & 255, blue = mask[off + 2] & 255;
                        if (mode == CompositeMode.SRC_OVER) {
                            pixels[pos] = GlyphMaskCache.blendLCD(pixels[pos], paint.sample(x + .5, y + .5), coverage,
                                    g, blue);
                            continue;
                        }
                        coverage = (coverage + g + blue + 1) / 3;
                    }
                } else if (kind[i] == ROUND || !aligned[i]) {
                    double area = coverage(i, x, y, 0);
                    if (inset[i] > 0)
                        area -= coverage(i, x, y, inset[i]);
                    coverage = Math.clamp((int) (area * 255 + .5), 0, 255);
                }
                if (coverage != 0)
                    pixels[pos] = ARGB.blend(mode, paint.sample(x + .5, y + .5), pixels[pos], coverage);
            }
        }
    }

    private static void fillOver(int[] dst, int offset, int length, int color) {
        for (int i = 0; i < length; i++) {
            dst[offset + i] = ARGB.over(color, dst[offset + i]);
        }
    }

    private static void drawRow(int[] src, int s, int[] dst, int d, int length, CompositeMode mode, int opacity) {
        if (mode == CompositeMode.SRC) {
            if (opacity == 255) {
                System.arraycopy(src, s, dst, d, length);
            } else {
                for (int i = 0; i < length; i++) {
                    dst[d + i] = ARGB.scale(src[s + i], opacity);
                }
            }
        } else if (opacity == 255) {
            for (int i = 0; i < length; i++) {
                dst[d + i] = ARGB.over(src[s + i], dst[d + i]);
            }
        } else {
            for (int i = 0; i < length; i++) {
                dst[d + i] = ARGB.over(src[s + i], dst[d + i], opacity);
            }
        }
    }

    private double coverage(int i, int x, int y, double d) {
        double l = x0[i] + d, r = x1[i] - d, t = y0[i] + d, b = y1[i] - d;
        if (l >= r || t >= b || x + 1 <= l || x >= r || y + 1 <= t || y >= b)
            return 0;
        double cx = x + .5, cy = y + .5;
        double a = rx[i] - d, h = ry[i] - d;
        double dx = a - Math.min(cx - l, r - cx), dy = h - Math.min(cy - t, b - cy);
        if (a > 0 && h > 0 && dx > 0 && dy > 0) {
            double u = dx / a, v = dy / h;
            double error = u * u + v * v - 1;
            if (!antialias[i])
                return error <= 0 ? 1 : 0;
            double gx = u / a, gy = v / h;
            double distance = error / (2 * Math.sqrt(gx * gx + gy * gy));
            return Math.clamp(.5 - distance, 0, 1);
        }
        if (!antialias[i])
            return cx >= l && cx < r && cy >= t && cy < b ? 1 : 0;
        return (Math.min(x + 1, r) - Math.max(x, l)) * (Math.min(y + 1, b) - Math.max(y, t));
    }
}
