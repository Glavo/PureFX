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

/// Windowed edges retaining winding contributions left of the viewport.
final class LineBuffer {
    /// Directed segment endpoints.
    float[] x0 = new float[64], y0 = new float[64], x1 = new float[64], y1 = new float[64];

    /// Active edges and clip bounds.
    int size, left, top, right, bottom;

    /// Vertical range touched by retained edges.
    int minRow, maxRow;

    /// Dense strokes defer clipping until their sweep direction is known.
    private boolean adaptive;

    /// Whether the stored coordinates and clip are transposed.
    boolean transposed;

    /// First device row of the original clip, before microtile alignment.
    int clipTop;

    /// Enables axis selection before the first edge of a complex stroke.
    public void enableAdaptiveSweep(int verbs) {
        adaptive = verbs >= 256;
    }

    /// Starts an empty batch in device coordinates.
    public void reset(int left, int top, int right, int bottom) {
        adaptive = transposed = false;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        minRow = bottom;
        maxRow = top;
        size = 0;
    }

    /// Clips only the vertical extent. Horizontal edges have zero signed area.
    void accept(float ax, float ay, float bx, float by) {
        if (!Float.isFinite(ax) || !Float.isFinite(ay) || !Float.isFinite(bx) || !Float.isFinite(by))
            return;
        if (!adaptive && outside(ax, ay, bx, by))
            return;
        if (size == x0.length) {
            int n = size * 2;
            x0 = Arrays.copyOf(x0, n);
            y0 = Arrays.copyOf(y0, n);
            x1 = Arrays.copyOf(x1, n);
            y1 = Arrays.copyOf(y1, n);
        }
        if (adaptive) {
            store(ax, ay, bx, by);
            return;
        }
        collect(ax, ay, bx, by);
    }

    /// Rejects edges without a signed area contribution to the chosen window.
    private boolean outside(float ax, float ay, float bx, float by) {
        return ay == by || Math.max(ay, by) <= top || Math.min(ay, by) >= bottom || Math.min(ax, bx) >= right;
    }

    /// Tracks the active row range of a retained edge.
    private void collect(float ax, float ay, float bx, float by) {
        float u = Math.clamp(ay, top, bottom), v = Math.clamp(by, top, bottom);
        minRow = Math.min(minRow, (int) Math.min(u, v));
        maxRow = Math.max(maxRow, (int) Math.ceil(Math.max(u, v)));
        store(ax, ay, bx, by);
    }

    /// Appends to the current endpoint arrays.
    private void store(float ax, float ay, float bx, float by) {
        x0[size] = ax;
        y0[size] = ay;
        x1[size] = bx;
        y1[size++] = by;
    }

    /// Chooses a sweep before discarding horizontal edges or clipping to the work window.
    void prepare() {
        if (!adaptive)
            return;
        adaptive = false;
        transposed = preferX();
        if (transposed) {
            clipTop = top;
            int l = left, r = right;
            left = top;
            right = bottom;
            top = l & ~3;
            bottom = r;
            minRow = bottom;
            maxRow = top;
            float[] swap = x0;
            x0 = y0;
            y0 = swap;
            swap = x1;
            x1 = y1;
            y1 = swap;
        }
        int n = size;
        size = 0;
        for (int i = 0; i < n; i++) {
            float ax = x0[i], ay = y0[i], bx = x1[i], by = y1[i];
            if (!outside(ax, ay, bx, by))
                collect(ax, ay, bx, by);
        }
    }

    /// Total edge travel divided by span estimates mean active chains on each axis.
    private boolean preferX() {
        if (size < 512)
            return false;
        float l = x0[0], r = l, t = y0[0], b = t;
        double dx = 0, dy = 0;
        for (int i = 0; i < size; i++) {
            l = Math.min(l, Math.min(x0[i], x1[i]));
            r = Math.max(r, Math.max(x0[i], x1[i]));
            t = Math.min(t, Math.min(y0[i], y1[i]));
            b = Math.max(b, Math.max(y0[i], y1[i]));
            dx += Math.abs((double) x0[i] - x1[i]);
            dy += Math.abs((double) y0[i] - y1[i]);
        }
        double activeX = dx / Math.max(1, r - l);
        double activeY = dy / Math.max(1, b - t);
        // Transposition expands repeated vertical interiors into explicit microtiles.
        double pixels = Math.max(0, Math.min(right, r) - Math.max(left, l))
                * (double) Math.max(0, Math.min(bottom, b) - Math.max(top, t));
        return activeY >= 32 && activeY > 3 * activeX && pixels <= 16_777_216;
    }
}
