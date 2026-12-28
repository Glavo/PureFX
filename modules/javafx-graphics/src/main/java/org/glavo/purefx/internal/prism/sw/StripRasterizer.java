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

import java.util.Arrays;

/// Frame-local sparse four-row strips with repeated interiors and explicit boundary alpha.
final class StripRasterizer {
    /// Reusable microtile binning state.
    private final StripBinner bins = new StripBinner();

    /// Per-lane winding and a single active 4x4 area block.
    private final double[] winding = new double[4], area = new double[16];

    /// Strip bounds, alpha offsets and sample pitches.
    int[] x = new int[64], y = new int[64], end = new int[64], offset = new int[64], pitch = new int[64];

    /// Quantized samples.
    byte[] alphas = new byte[1024];

    /// Live descriptors and sample count.
    int count, used;

    /// Scratch strips ordered by device column, allocated only for dense horizontal strokes.
    private StripRasterizer columns;

    /// Discards the preceding frame.
    public void reset() {
        count = used = 0;
    }

    /// Extends all descriptor columns together.
    private void grow(int capacity) {
        x = Arrays.copyOf(x, capacity);
        y = Arrays.copyOf(y, capacity);
        end = Arrays.copyOf(end, capacity);
        offset = Arrays.copyOf(offset, capacity);
        pitch = Arrays.copyOf(pitch, capacity);
    }

    /// Appends coverage for one filled path.
    public void append(LineBuffer edges, int rule) {
        edges.prepare();
        if (edges.size == 0)
            return;
        if (edges.transposed) {
            if (columns == null)
                columns = new StripRasterizer();
            columns.reset();
            columns.integrate(edges, rule);
            transpose(columns, edges.clipTop, edges.bottom);
        } else {
            integrate(edges, rule);
        }
    }

    /// Integrates four-row bands in the selected coordinate system.
    private void integrate(LineBuffer edges, int rule) {
        bins.bin(edges, rule);
        int item = 0;
        for (int top = edges.minRow & ~3; top < edges.maxRow; top += 4) {
            System.arraycopy(bins.backdrop, top, winding, 0, 4);
            int cursor = edges.left & ~3;
            int band = (top >>> 2) * bins.pitch;
            while (item < bins.size) {
                int key = (int) (bins.keys[item] >>> 32);
                int column = key - band;
                if (Integer.compareUnsigned(column, bins.pitch) >= 0)
                    break;
                int left = column * 4;
                if (cursor < left)
                    emit(cursor, top, left, 1, winding);
                for (int i = 0; i < 4; i++)
                    Arrays.fill(area, i * 4, i * 4 + 4, winding[i]);
                do {
                    int fragment = (int) bins.keys[item++];
                    int index = fragment >>> 2, lane = fragment & 3;
                    double l = bins.lo[index] - left, r = bins.hi[index] - left, h = bins.height[index];
                    winding[lane] += h;
                    int p = 4 * lane;
                    int first = (int) l;
                    if (r <= first + 1) {
                        // A fragment confined to one column has a trapezoid there
                        // and contributes its full signed height to every later column.
                        area[p + first] += h * (first + 1 - (l + r) * 0.5);
                        for (int col = first + 1; col < 4; col++)
                            area[p + col] += h;
                    } else {
                        // The two ends are triangles. Complete columns between them
                        // sample the straight boundary at the column midpoint.
                        double rate = h / (r - l);
                        double leading = first + 1 - l;
                        area[p + first] += 0.5 * rate * leading * leading;
                        int last = (int) r;
                        for (int col = first + 1; col < last; col++)
                            area[p + col] += rate * (col + 0.5 - l);
                        if (last < 4) {
                            double trailing = r - last;
                            area[p + last] += h - 0.5 * rate * trailing * trailing;
                            for (int col = last + 1; col < 4; col++)
                                area[p + col] += h;
                        }
                    }
                } while (item < bins.size && (int) (bins.keys[item] >>> 32) == key);
                emit(left, top, Math.min(left + 4, edges.right), 4, area);
                cursor = left + 4;
            }
            if (cursor < edges.right)
                emit(cursor, top, edges.right, 1, winding);
        }
    }

    /// Restores row-major strip order without materializing a rectangular coverage mask.
    private void transpose(StripRasterizer source, int clipTop, int clipRight) {
        // Each source strip spans four device columns and one or more four-row bands.
        // Reuse the consumed bin keys. A stable sort preserves left-to-right order.
        long[] keys = source.bins.keys;
        int n = 0;
        for (int i = 0; i < source.count; i++) {
            for (int top = source.x[i]; top < source.end[i]; top += 4) {
                if (n == keys.length)
                    keys = Arrays.copyOf(keys, n * 2);
                keys[n++] = ((long) top << 32) | i;
            }
        }
        source.bins.keys = keys;
        source.bins.order.sort(keys, n);
        for (int k = 0; k < n; k++) {
            int i = (int) keys[k], top = (int) (keys[k] >>> 32);
            int first = source.y[i], last = Math.min(first + 4, clipRight);
            int stride = source.pitch[i], base = source.offset[i];
            if (used + 16 > alphas.length)
                alphas = Arrays.copyOf(alphas, alphas.length * 2);
            int any = 0;
            for (int row = 0; row < 4; row++) {
                int pos = used + 4 * row;
                if (top + row < clipTop || top + row >= source.end[i]) {
                    Arrays.fill(alphas, pos, pos + 4, (byte) 0);
                    continue;
                }
                int p = base + (stride == 1 ? 0 : row);
                for (int col = 0; col < 4; col++) {
                    byte value = source.alphas[p + col * stride];
                    alphas[pos + col] = value;
                    any |= value;
                }
            }
            if (any != 0)
                commit(first, top, last, 4);
        }
    }

    /// Stores one repeated interior column or a complete boundary microtile.
    private void emit(int left, int top, int right, int stride, double[] values) {
        int n = 4 * stride;
        if (used + n > alphas.length)
            alphas = Arrays.copyOf(alphas, alphas.length * 2);
        int any = 0;
        for (int i = 0; i < n; i++) {
            int alpha = (int) Math.round(Math.clamp(values[i], 0, 1) * 255);
            alphas[used + i] = (byte) alpha;
            any |= alpha;
        }
        if (any != 0)
            commit(left, top, right, stride);
    }

    /// Publishes a nonempty microtile or repeated span.
    private void commit(int left, int top, int right, int stride) {
        if (count == x.length)
            grow(count * 2);
        x[count] = left;
        y[count] = top;
        end[count] = right;
        offset[count] = used;
        pitch[count++] = stride;
        used += 4 * stride;
    }
}
