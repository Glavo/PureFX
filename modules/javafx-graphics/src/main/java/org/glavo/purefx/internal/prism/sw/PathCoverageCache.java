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
import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.RectangularShape;
import com.sun.javafx.geom.Shape;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.BasicStroke;
import com.sun.prism.CompositeMode;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Objects;

/// The submitting thread owns this cache. Published coverage remains valid through eviction.
public final class PathCoverageCache {
    private static final int MAX_PATHS = 2048;
    private static final int MAX_STRIPS = 131_072;
    private static final int MAX_OUTLINE_COMMANDS = 131_072;
    private static final int MASK_MARGIN = 256;
    private final LinkedHashMap<Key, Coverage> entries = new LinkedHashMap<>(64, .75f, true);
    private final LinkedHashMap<Key, Outline> outlines = new LinkedHashMap<>(32, .75f, true);
    private final Key probe = new Key();
    private final Scratch[] scratch = new Scratch[PureRasterWorkers.lanes()];
    private final Job hit = new Job();
    private Path2D snapshot;
    private int retained, outlineCommands;

    public void clear() {
        entries.clear();
        outlines.clear();
        retained = outlineCommands = 0;
        Arrays.fill(scratch, null);
        hit.coverage = null;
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

        Shape outline = stroke == null ? shape : stroke.createStrokedShape(shape);
        Coverage coverage = rasterize(outline, transform, width, height, aa);
        if (coverage != null && coverage.starts.length <= MAX_STRIPS && cacheable(shape, stroke))
            store(Key.snapshot(shape, stroke, transform, width, height, aa), coverage);
        return coverage;
    }

    static boolean canBatch(Path2D path, BasicStroke stroke) {
        // Tiny paths cost less to rasterize immediately than to queue and dispatch.
        return path.getNumCommands() >= 16 && cacheable(path, stroke)
                && (stroke == null || stroke.getType() == BasicStroke.TYPE_CENTERED);
    }

    private static boolean cacheable(Shape shape, BasicStroke stroke) {
        return !(shape instanceof Path2D path && path.getNumCommands() > 16_384)
                && (stroke == null || !stroke.isDashed() || stroke.getDashArray().length <= 1024);
    }

    private void store(Key key, Coverage coverage) {
        if (coverage == null || coverage.starts.length > MAX_STRIPS || entries.containsKey(key))
            return;
        while (entries.size() >= MAX_PATHS || retained + coverage.starts.length > MAX_STRIPS)
            retained -= entries.pollFirstEntry().getValue().starts.length;
        entries.put(key, coverage);
        retained += coverage.starts.length;
    }

    private static final class Scratch {
        final PathFlattener flattener = new PathFlattener();
        final LineBuffer lines = new LineBuffer();
        final StripRasterizer strips = new StripRasterizer();
    }

    private Coverage rasterize(Shape outline, BaseTransform transform, int width, int height, boolean aa) {
        int lane = PureRasterWorkers.currentLane();
        Scratch work = scratch[lane];
        if (work == null)
            scratch[lane] = work = new Scratch();
        var lines = work.lines;
        lines.reset(0, 0, width, height);
        if (outline instanceof Path2D path)
            lines.enableAdaptiveSweep(path.getNumCommands());
        int rule = work.flattener.flatten(outline.getPathIterator(null), transform, lines);
        var strips = work.strips;
        strips.reset();
        strips.append(lines, rule);
        return strips.count == 0 ? null : new Coverage(strips, height, aa);
    }

    // A stroke is defined in user space. Its dashes and joins survive changes of the device transform.
    private record Outline(Key source, Path2D path, RectBounds bounds, int commands) {}

    private Outline outline(Path2D shape, BasicStroke stroke) {
        probe.set(shape, stroke, BaseTransform.IDENTITY_TRANSFORM, 0, 0, false);
        Outline outline = outlines.get(probe);
        probe.release();
        if (outline != null)
            return outline;
        Key source = Key.snapshot(shape, stroke, BaseTransform.IDENTITY_TRANSFORM, 0, 0, false);
        Shape expanded = stroke == null ? source.shape : stroke.createStrokedShape(shape);
        Path2D path = expanded instanceof Path2D p ? p : new Path2D(expanded);
        int commands = path.getNumCommands() + (stroke == null ? 0 : shape.getNumCommands());
        outline = new Outline(source, path, path.getBounds(), commands);
        if (commands <= MAX_OUTLINE_COMMANDS) {
            while (outlines.size() >= MAX_PATHS || outlineCommands + commands > MAX_OUTLINE_COMMANDS)
                outlineCommands -= outlines.pollFirstEntry().getValue().commands;
            outlines.put(source, outline);
            outlineCommands += commands;
        }
        return outline;
    }

    static final class Job {
        private Key key;
        private Path2D outline;
        private BaseTransform transform;
        Coverage coverage;
        int dx, dy, command;
        Job next;

        boolean share(Job other) {
            if (outline != other.outline || !key.equals(other.key))
                return false;
            other.next = next;
            next = other;
            return true;
        }
    }

    /// Only misses escape the submitting thread. Workers see frozen geometry and transforms.
    Job prepare(Path2D shape, BasicStroke stroke, BaseTransform transform, int width, int height, boolean aa) {
        Outline outline = outline(shape, stroke);
        int dx = 0, dy = 0;
        if (aa && transform.isTranslateOrIdentity()) {
            // Share a complete mask across integer shifts, including pixels outside the current viewport.
            // Keep oversized paths clipped to the target instead of allocating an unbounded mask.
            var b = outline.bounds;
            double x = transform.getMxt(), y = transform.getMyt();
            double l = Math.min(0, Math.floor(b.getMinX())), t = Math.min(0, Math.floor(b.getMinY()));
            double w = Math.ceil(b.getMaxX()) - l + 1, h = Math.ceil(b.getMaxY()) - t + 1;
            if (w > 0 && h > 0 && w <= width + MASK_MARGIN && h <= height + MASK_MARGIN
                    && Math.abs(x) <= width + MASK_MARGIN && Math.abs(y) <= height + MASK_MARGIN
                    && l >= -MASK_MARGIN && t >= -MASK_MARGIN) {
                dx = (int) (Math.floor(x) + l);
                dy = (int) (Math.floor(y) + t);
                transform = BaseTransform.getTranslateInstance(x - dx, y - dy);
                width = (int) w;
                height = (int) h;
            }
        }
        Key source = outline.source;
        probe.set(source.shape, source.stroke, transform, width, height, aa);
        Coverage cached = entries.get(probe);
        probe.release();
        Job job;
        if (cached == null) {
            job = new Job();
            job.key = new Key();
            job.key.set(source.shape, source.stroke, transform, width, height, aa);
            job.transform = transform.copy();
            job.outline = outline.path;
            if (outline.commands > MAX_OUTLINE_COMMANDS) {
                rasterize(job);
                if (job.coverage == null)
                    return null;
                publish(job);
            }
        } else {
            job = hit;
            job.coverage = cached;
        }
        job.dx = dx;
        job.dy = dy;
        return job;
    }

    void rasterize(Job job) {
        Key key = job.key;
        job.coverage = rasterize(job.outline, job.transform, key.width, key.height, key.aa);
    }

    void publish(Job job) {
        store(job.key, job.coverage);
    }

    private static final class Key {
        private Shape shape;
        private BasicStroke stroke;
        private double xx, xy, tx, yx, yy, ty;
        private int width, height;
        private boolean aa;

        static Key snapshot(Shape shape, BasicStroke stroke, BaseTransform transform, int width, int height, boolean aa) {
            Key key = new Key();
            BasicStroke frozen = stroke == null ? null : stroke.copy();
            if (frozen != null && frozen.isDashed())
                frozen.set(stroke.getDashArray().clone(), stroke.getDashPhase());
            key.set(shape.copy(), frozen, transform, width, height, aa);
            return key;
        }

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

        /// Composites a clipped tile directly from the nonempty spans of the mask.
        void render(int[] pixels, int stride, int l, int t, int r, int b, int dx, int dy,
                RasterPaint paint, CompositeMode mode) {
            int x = l - dx;
            for (int row = (t - dy) & ~3; row < b - dy; row += 4) {
                int band = (row - top) >>> 2;
                int end = rows[band + 1];
                for (int i = first(rows[band], end, x); i < end && starts[i] < r - dx; i++) {
                    int from = Math.max(l, starts[i] + dx), to = Math.min(r, ends[i] + dx);
                    int address = addresses[i];
                    for (int y = Math.max(t, row + dy); y < Math.min(b, row + dy + 4); y++) {
                        int lane = y - dy - row;
                        int sample = address < 0 ? ~address + lane : address + 4 * lane + from - dx - starts[i];
                        int step = address < 0 ? 0 : 1;
                        int pos = y * stride + from;
                        for (int col = from; col < to; col++, pos++, sample += step) {
                            int alpha = samples[sample] & 255;
                            if (alpha != 0)
                                pixels[pos] = ARGB.blend(mode, paint.sample(col + .5, y + .5), pixels[pos], alpha);
                        }
                    }
                }
            }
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
