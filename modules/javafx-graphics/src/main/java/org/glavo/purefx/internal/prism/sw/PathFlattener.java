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

import com.sun.javafx.geom.PathIterator;
import com.sun.javafx.geom.transform.BaseTransform;

/// Iterative Wang subdivision in transformed coordinates.
final class PathFlattener {
    /// Device mapping.
    private double a, b, c, d, e, f;

    /// Current point and contour start.
    private double x, y, sx, sy;

    /// Maximum deviation in destination units.
    private static final double TOLERANCE = 0.003;

    /// Closure policy and contour state.
    private boolean open, drawn;

    /// Borrowed destination during traversal.
    private LineBuffer sink;
    private final float[] coords = new float[6];

    int flatten(PathIterator iterator, BaseTransform tx, LineBuffer output) {
        a = tx.getMxx();
        b = tx.getMxy();
        c = tx.getMxt();
        d = tx.getMyx();
        e = tx.getMyy();
        f = tx.getMyt();
        sink = output;
        open = drawn = false;
        sx = sy = 0;
        int rule = iterator.getWindingRule();
        for (; !iterator.isDone(); iterator.next()) {
            switch (iterator.currentSegment(coords)) {
                case PathIterator.SEG_MOVETO -> moveTo(coords[0], coords[1]);
                case PathIterator.SEG_LINETO -> lineTo(coords[0], coords[1]);
                case PathIterator.SEG_QUADTO -> quadTo(coords[0], coords[1], coords[2], coords[3]);
                case PathIterator.SEG_CUBICTO ->
                    cubicTo(coords[0], coords[1], coords[2], coords[3], coords[4], coords[5]);
                case PathIterator.SEG_CLOSE -> end();
                default -> throw new IllegalArgumentException("Unknown path segment");
            }
        }
        end();
        sink = null;
        return rule;
    }

    /// Completes a nonempty contour, adding at most one closing edge.
    private void end() {
        if (open) {
            if (drawn && (x != sx || y != sy)) {
                emit(sx, sy);
            }
            open = false;
        }
    }

    /// Begins a transformed contour.
    private void moveTo(float px, float py) {
        end();
        sx = a * px + b * py + c;
        sy = d * px + e * py + f;
        start();
    }

    /// Establishes the current point.
    private void start() {
        open = true;
        drawn = false;
        x = sx;
        y = sy;
    }

    /// Advances to a transformed endpoint.
    private void emit(double u, double v) {
        sink.accept((float) x, (float) y, (float) u, (float) v);
        x = u;
        y = v;
        drawn = true;
    }

    /// Emits a straight edge.
    private void lineTo(float px, float py) {
        if (!open)
            start();
        emit(a * px + b * py + c, d * px + e * py + f);
    }

    /// Upper bound on segments emitted per curve to prevent stalls under extreme scales.
    private static final int MAX_SEGMENTS = 1 << 16;

    /// Wang's bound is degree * (degree - 1) * max second difference / (8 * n^2).
    private int count(double bound) {
        double n = Math.ceil(Math.sqrt(bound / TOLERANCE));
        if (!(n >= 1)) {
            return 1;
        }
        return (int) Math.min(n, MAX_SEGMENTS);
    }

    /// Samples a quadratic and forwards the exact endpoint.
    private void quadTo(float cx, float cy, float px, float py) {
        if (!open)
            start();
        double x0 = x, y0 = y, x1 = a * cx + b * cy + c, y1 = d * cx + e * cy + f;
        double x2 = a * px + b * py + c, y2 = d * px + e * py + f;
        double qx = x0 - 2 * x1 + x2, qy = y0 - 2 * y1 + y2;
        int n = count(0.25 * Math.sqrt(qx * qx + qy * qy));
        if (n > 1) {
            double h = 1.0 / n;
            double dx = h * (2 * (x1 - x0) + h * qx), dy = h * (2 * (y1 - y0) + h * qy);
            double ddx = 2 * h * h * qx, ddy = 2 * h * h * qy;
            for (int i = 1; i < n; i++) {
                if ((i & 63) == 0) {
                    double t = (double) i / n, s = 1 - t;
                    emit(s * s * x0 + 2 * s * t * x1 + t * t * x2, s * s * y0 + 2 * s * t * y1 + t * t * y2);
                    dx = h * (2 * (x1 - x0) + (2 * t + h) * qx);
                    dy = h * (2 * (y1 - y0) + (2 * t + h) * qy);
                } else {
                    emit(x + dx, y + dy);
                    dx += ddx;
                    dy += ddy;
                }
            }
        }
        emit(x2, y2);
    }

    /// Samples a cubic using the larger transformed second difference.
    private void cubicTo(float ax, float ay, float bx, float by, float px, float py) {
        if (!open)
            start();
        double x0 = x, y0 = y, x1 = a * ax + b * ay + c, y1 = d * ax + e * ay + f;
        double x2 = a * bx + b * by + c, y2 = d * bx + e * by + f;
        double x3 = a * px + b * py + c, y3 = d * px + e * py + f;
        double qx = x0 - 2 * x1 + x2, qy = y0 - 2 * y1 + y2;
        double rx = x1 - 2 * x2 + x3, ry = y1 - 2 * y2 + y3;
        int n = count(0.75 * Math.sqrt(Math.max(qx * qx + qy * qy, rx * rx + ry * ry)));
        if (n > 1) {
            double h = 1.0 / n, ux = rx - qx, uy = ry - qy;
            double dddx = 6 * h * h * h * ux, dddy = 6 * h * h * h * uy;
            // Restart forward differences periodically to bound accumulated error on long curves.
            for (int base = 0; base < n; base += 64) {
                double t = (double) base / n, s = 1 - t;
                if (base != 0) {
                    emit(s * s * s * x0 + 3 * s * s * t * x1 + 3 * s * t * t * x2 + t * t * t * x3,
                            s * s * s * y0 + 3 * s * s * t * y1 + 3 * s * t * t * y2 + t * t * t * y3);
                }
                double a = 3 * (2 * t + h), b = 3 * t * (t + h) + h * h;
                double dx = h * (3 * (x1 - x0) + a * qx + b * ux);
                double dy = h * (3 * (y1 - y0) + a * qy + b * uy);
                double ddx = 6 * h * h * (qx + (t + h) * ux);
                double ddy = 6 * h * h * (qy + (t + h) * uy);
                int limit = Math.min(base + 64, n);
                for (int i = base + 1; i < limit; i++) {
                    emit(x + dx, y + dy);
                    dx += ddx;
                    dy += ddy;
                    ddx += dddx;
                    ddy += dddy;
                }
            }
        }
        emit(x3, y3);
    }
}
