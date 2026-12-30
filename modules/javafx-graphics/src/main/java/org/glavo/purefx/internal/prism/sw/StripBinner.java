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

/// Splits edges at scanline and four-column boundaries, then sorts by microtile.
final class StripBinner {
    /// Row-major microtile, fragment index and two-bit scanline within the band.
    long[] keys = new long[256];

    /// Horizontal limits and signed vertical extent of each trapezoid.
    double[] lo = new double[256], hi = new double[256], height = new double[256];

    /// Initial winding per scanline.
    double[] backdrop = new double[64];

    /// Live fragments and row pitch in tiles.
    int size, pitch;

    /// Stable ordering for fragments that share a microtile.
    final KeySort order = new KeySort();

    /// Active boundaries of the requested fill.
    private final WindingSweep sweep = new WindingSweep();

    /// Bins directed fill boundaries without allocating fragment objects.
    void bin(LineBuffer edges, int rule) {
        size = 0;
        pitch = Math.ceilDiv(edges.right, 4);
        int n = Math.ceilDiv(edges.maxRow, 4) * 4;
        if (backdrop.length < n)
            backdrop = new double[n];
        Arrays.fill(backdrop, edges.minRow & ~3, n, 0);
        sweep.emit(edges, rule, this, order);
        order.sort(keys, size);
    }

    /// Integrates one boundary interval without rounding its endpoints to a new float line.
    void segment(LineBuffer edges, int i, double slope, double low, double high, int direction) {
        double x = edges.x0[i], y = edges.y0[i];
        for (int row = (int) low; row < high; row++) {
            double a = Math.max(row, low), b = Math.min(row + 1, high);
            double l = x + (a - y) * slope, r = x + (b - y) * slope;
            split(row, Math.min(l, r), Math.max(l, r), direction * (b - a), edges);
        }
    }

    /// Advances horizontally by one microtile per DDA step.
    private void split(int row, double l, double r, double dy, LineBuffer edges) {
        int left = edges.left & ~3;
        if (r <= left) {
            backdrop[row] += dy;
            return;
        }
        if (l >= edges.right)
            return;
        // Most flattened segments fit in a single microtile.
        if (l >= left && r <= edges.right && r <= ((int) l & ~3) + 4) {
            add(row, l, r, dy);
            return;
        }
        double rate = dy / (r - l);
        if (l < left) {
            backdrop[row] += (left - l) * rate;
            l = left;
        }
        r = Math.min(r, edges.right);
        while (l < r) {
            double to = Math.min(r, ((long) l & ~3L) + 4);
            add(row, l, to, (to - l) * rate);
            l = to;
        }
    }

    /// Adds a fragment with a stable secondary index.
    private void add(int row, double l, double r, double h) {
        if (size == keys.length) {
            int n = size * 2;
            keys = Arrays.copyOf(keys, n);
            lo = Arrays.copyOf(lo, n);
            hi = Arrays.copyOf(hi, n);
            height = Arrays.copyOf(height, n);
        }
        int tile = (row >>> 2) * pitch + ((int) l >>> 2);
        keys[size] = ((long) tile << 32) | ((long) size << 2) | (row & 3);
        lo[size] = l;
        hi[size] = r;
        height[size++] = h;
    }
}
