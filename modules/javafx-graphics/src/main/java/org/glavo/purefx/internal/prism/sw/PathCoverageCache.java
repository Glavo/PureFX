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

import com.sun.javafx.geom.Area;
import com.sun.javafx.geom.CubicCurve2D;
import com.sun.javafx.geom.GeneralShapePair;
import com.sun.javafx.geom.Line2D;
import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.QuadCurve2D;
import com.sun.javafx.geom.RectangularShape;
import com.sun.javafx.geom.Shape;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.BasicStroke;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Objects;

/// The submitting thread owns this cache. Published coverage remains valid through eviction.
public final class PathCoverageCache {
    private static final int MAX_PATHS = 2048;
    private static final int MAX_STRIPS = 131_072;
    private final LinkedHashMap<Key, Coverage> entries = new LinkedHashMap<>(64, .75f, true);
    private final Key probe = new Key();
    private final PathFlattener flattener = new PathFlattener();
    private LineBuffer lines;
    private StripRasterizer strips;
    private Path2D snapshot;
    private int retained;

    public void clear() {
        entries.clear();
        retained = 0;
        lines = null;
        strips = null;
        snapshot = null;
    }

    // Some Shape implementations, including NGCanvas's transformed path, do not support copy().
    private Shape geometry(Shape shape) {
        if (shape instanceof Path2D || shape instanceof Line2D || shape instanceof RectangularShape
                || shape instanceof CubicCurve2D || shape instanceof QuadCurve2D)
            return shape;
        if (shape instanceof GeneralShapePair pair)
            shape = combine(pair);
        if (snapshot == null)
            snapshot = new Path2D();
        var iterator = shape.getPathIterator(null);
        snapshot.reset();
        snapshot.setWindingRule(iterator.getWindingRule());
        snapshot.append(iterator, false);
        return snapshot;
    }

    private static Area combine(GeneralShapePair pair) {
        var outer = new Area(pair.getOuterShape());
        var inner = new Area(pair.getInnerShape());
        if (pair.getCombinationType() == GeneralShapePair.TYPE_INTERSECT)
            outer.intersect(inner);
        else
            outer.subtract(inner);
        return outer;
    }

    /// Returns a sparse device-space mask, or null if the viewport receives no coverage.
    public Coverage get(Shape shape, BasicStroke stroke, BaseTransform transform, int width, int height, boolean aa) {
        if (width <= 0 || height <= 0)
            return null;
        shape = geometry(shape);
        probe.set(shape, stroke, transform, width, height, aa);
        Coverage hit = entries.get(probe);
        probe.release();
        if (hit != null)
            return hit;

        if (lines == null) {
            lines = new LineBuffer();
            strips = new StripRasterizer();
        }
        lines.reset(0, 0, width, height);
        // Expand the stroke before transforming to preserve user-space dashes, caps and joins.
        Shape outline = stroke == null ? shape : stroke.createStrokedShape(shape);
        if (outline instanceof Path2D path)
            lines.enableAdaptiveSweep(path.getNumCommands());
        int rule = flattener.flatten(outline.getPathIterator(null), transform, lines);
        strips.reset();
        strips.append(lines, rule);
        if (strips.count == 0)
            return null;

        Coverage coverage = new Coverage(strips, height, aa);
        if (strips.count <= MAX_STRIPS && !(shape instanceof Path2D path && path.getNumCommands() > 16_384)
                && (stroke == null || !stroke.isDashed() || stroke.getDashArray().length <= 1024)) {
            while (entries.size() >= MAX_PATHS || retained + strips.count > MAX_STRIPS) {
                retained -= entries.pollFirstEntry().getValue().starts.length;
            }
            Key key = new Key();
            BasicStroke frozen = stroke == null ? null : stroke.copy();
            if (frozen != null && frozen.isDashed())
                frozen.set(stroke.getDashArray().clone(), stroke.getDashPhase());
            key.set(shape.copy(), frozen, transform, width, height, aa);
            entries.put(key, coverage);
            retained += strips.count;
        }
        return coverage;
    }

    private static final class Key {
        private Shape shape;
        private BasicStroke stroke;
        private double xx, xy, tx, yx, yy, ty;
        private int width, height;
        private boolean aa;

        void set(Shape shape, BasicStroke stroke, BaseTransform transform, int width, int height, boolean aa) {
            this.shape = shape;
            this.stroke = stroke;
            this.width = width;
            this.height = height;
            this.aa = aa;
            xx = transform.getMxx();
            xy = transform.getMxy();
            tx = transform.getMxt();
            yx = transform.getMyx();
            yy = transform.getMyy();
            ty = transform.getMyt();
        }

        void release() {
            shape = null;
            stroke = null;
        }

        @Override
        public int hashCode() {
            int h = 31 * shape.hashCode() + Objects.hashCode(stroke);
            h = 31 * h + width;
            h = 31 * h + height;
            h = 31 * h + Double.hashCode(xx);
            h = 31 * h + Double.hashCode(xy);
            h = 31 * h + Double.hashCode(tx);
            h = 31 * h + Double.hashCode(yx);
            h = 31 * h + Double.hashCode(yy);
            h = 31 * h + Double.hashCode(ty);
            return 31 * h + Boolean.hashCode(aa);
        }

        @Override
        public boolean equals(Object other) {
            // BasicStroke.equals omits the inner/outer alignment.
            return other instanceof Key k && width == k.width && height == k.height && aa == k.aa
                    && xx == k.xx && xy == k.xy && tx == k.tx && yx == k.yx && yy == k.yy && ty == k.ty
                    && Objects.equals(stroke, k.stroke) && (stroke == null || stroke.getType() == k.stroke.getType())
                    && shape.equals(k.shape);
        }
    }

    /// Immutable four-row bands. Negative addresses encode a repeated interior column.
    public static final class Coverage {
        public final int left, top, right, bottom;
        private final int[] rows, starts, ends, addresses;
        private final byte[] samples;

        private Coverage(StripRasterizer strips, int height, boolean aa) {
            int n = strips.count;
            starts = Arrays.copyOf(strips.x, n);
            ends = Arrays.copyOf(strips.end, n);
            addresses = new int[n];
            samples = Arrays.copyOf(strips.alphas, strips.used);
            if (!aa) {
                for (int i = 0; i < samples.length; i++)
                    samples[i] = (byte) (samples[i] >> 7);
            }
            top = strips.y[0];
            bottom = Math.min(height, strips.y[n - 1] + 4);
            rows = new int[((strips.y[n - 1] - top) >>> 2) + 2];
            int row = 0, l = starts[0], r = ends[0];
            for (int i = 0; i < n; i++) {
                int band = (strips.y[i] - top) >>> 2;
                while (row < band)
                    rows[++row] = i;
                l = Math.min(l, starts[i]);
                r = Math.max(r, ends[i]);
                addresses[i] = strips.pitch[i] == 1 ? ~strips.offset[i] : strips.offset[i];
            }
            rows[row + 1] = n;
            left = l;
            right = r;
        }

        private int first(int lo, int hi, int x) {
            while (hi - lo > 4) {
                int mid = (lo + hi) >>> 1;
                if (ends[mid] <= x)
                    lo = mid + 1;
                else
                    hi = mid;
            }
            while (lo < hi && ends[lo] <= x)
                lo++;
            return lo;
        }

        public int alpha(int x, int y) {
            if (x < left || x >= right || y < top || y >= bottom)
                return 0;
            int band = (y - top) >>> 2;
            int end = rows[band + 1];
            int i = first(rows[band], end, x);
            if (i >= end || x < starts[i])
                return 0;
            int address = addresses[i];
            int sample = address < 0 ? ~address + (y & 3) : address + 4 * (y & 3) + x - starts[i];
            return samples[sample] & 255;
        }

        /// Writes a tightly packed tile of unsigned alpha, including zeros outside the path.
        public void copy(int x, int y, int width, int height, byte[] dst) {
            Arrays.fill(dst, 0, width * height, (byte) 0);
            int y0 = Math.max(top, y), y1 = Math.min(bottom, y + height);
            if (y0 >= y1 || x >= right || x + width <= left)
                return;
            for (int row = y0 & ~3; row < y1; row += 4) {
                int band = (row - top) >>> 2;
                int end = rows[band + 1];
                for (int i = first(rows[band], end, x); i < end && starts[i] < x + width; i++) {
                    int l = Math.max(x, starts[i]), r = Math.min(x + width, ends[i]);
                    int address = addresses[i];
                    for (int j = Math.max(y0, row); j < Math.min(y1, row + 4); j++) {
                        int p = (j - y) * width + l - x;
                        if (address < 0)
                            Arrays.fill(dst, p, p + r - l, samples[~address + j - row]);
                        else
                            System.arraycopy(samples, address + 4 * (j - row) + l - starts[i], dst, p, r - l);
                    }
                }
            }
        }
    }
}
