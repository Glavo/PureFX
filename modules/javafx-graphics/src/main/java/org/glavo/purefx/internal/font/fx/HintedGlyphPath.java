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

import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.PathIterator;

import java.util.Arrays;

/// Flattens glyphs on Oruto's 26.6 grid before translating to the pen position.
final class HintedGlyphPath {
    private static final int LIMIT = 16;
    private static final int MAX_EDGES = 16384;

    // Non-horizontal edges in screen coordinates, stored as x0, y0, x1, y1.
    float[] edges = new float[512];
    int used;
    private int scale;
    private float phase;
    private float startX, startY, lastX, lastY;
    private double x, y;

    boolean flatten(Path2D path, float phase, int scale) {
        this.scale = scale;
        this.phase = phase;
        used = 0;
        byte[] commands = path.getCommandsNoClone();
        float[] coords = path.getFloatCoordsNoClone();
        int n = 0;
        for (int i = 0; i < path.getNumCommands(); i++) {
            switch (commands[i]) {
                case PathIterator.SEG_MOVETO -> moveTo(coords[n++], coords[n++]);
                case PathIterator.SEG_LINETO -> lineTo(coords[n++], coords[n++]);
                case PathIterator.SEG_QUADTO -> quadTo(coords[n++], coords[n++], coords[n++], coords[n++]);
                case PathIterator.SEG_CUBICTO -> cubicTo(coords[n++], coords[n++], coords[n++],
                        coords[n++], coords[n++], coords[n++]);
                case PathIterator.SEG_CLOSE -> addEdge(startX, startY);
                default -> throw new AssertionError();
            }
            if (used >= MAX_EDGES * 4) {
                return false;
            }
        }
        return true;
    }

    private void addEdge(float px, float py) {
        if (py != lastY && used < MAX_EDGES * 4) {
            if (used == edges.length) {
                edges = Arrays.copyOf(edges, used * 2);
            }
            edges[used++] = lastX;
            edges[used++] = lastY;
            edges[used++] = px;
            edges[used++] = py;
        }
        lastX = px;
        lastY = py;
    }

    /// Converts a fitted coordinate to the outline grid before subdivision.
    private double grid(float value) {
        return Math.floor(value * 64.0 * scale) * 4;
    }

    /// Starts a contour at its quantized origin.
    private void moveTo(float px, float py) {
        x = grid(px);
        y = grid(-py);
        startX = lastX = (float) (x / (256 * scale)) + phase;
        startY = lastY = (float) (-y / (256 * scale));
    }

    /// Emits an endpoint on the coverage grid.
    private void point(double u, double v) {
        addEdge((float) (u / (256 * scale)) + phase, (float) (-v / (256 * scale)));
    }

    /// Ends a straight edge at a fitted outline point.
    private void lineTo(float px, float py) {
        x = grid(px);
        y = grid(-py);
        point(x, y);
    }

    /// Samples at dyadic intervals with at most 1/16 pixel deviation from the chord.
    private void quadTo(float cx, float cy, float px, float py) {
        double u = grid(cx), v = grid(-cy), endX = grid(px), endY = grid(-py);
        double ax = endX - 2 * u + x, ay = endY - 2 * v + y;
        double error = Math.max(Math.abs(ax), Math.abs(ay));
        int count = 1;
        while (Math.floor(error) > 64 && count < (1 << LIMIT)) {
            error *= .25;
            count *= 2;
        }
        for (int i = 1; i < count; i++) {
            double t = (double) i / count;
            point(Math.floor(x + t * (2 * (u - x) + t * ax)), Math.floor(y + t * (2 * (v - y) + t * ay)));
        }
        point(endX, endY);
        x = endX;
        y = endY;
    }

    /// Subdivides cubic outlines before applying the pen origin.
    private void cubicTo(float ax, float ay, float bx, float by, float px, float py) {
        double endX = grid(px), endY = grid(-py);
        cubic(x, y, grid(ax), grid(-ay), grid(bx), grid(-by), endX, endY, 0);
        x = endX;
        y = endY;
    }

    /// Checks both control points against the corresponding chord trisections.
    private static boolean flat(double a, double b, double c, double d) {
        return Math.abs(3 * b - 2 * a - d) <= 128 && Math.abs(3 * c - a - 2 * d) <= 128;
    }

    /// Bisects at the midpoint, rounding each new control only once.
    private void cubic(double x0, double y0, double x1, double y1, double x2, double y2,
            double x3, double y3, int depth) {
        if (depth == LIMIT || flat(x0, x1, x2, x3) && flat(y0, y1, y2, y3)) {
            point(x3, y3);
            return;
        }
        double ax = x0 + 2 * x1 + x2, ay = y0 + 2 * y1 + y2;
        double bx = x1 + 2 * x2 + x3, by = y1 + 2 * y2 + y3;
        double mx = Math.floor((ax + bx) / 8), my = Math.floor((ay + by) / 8);
        cubic(x0, y0, Math.floor((x0 + x1) / 2), Math.floor((y0 + y1) / 2),
                Math.floor(ax / 4), Math.floor(ay / 4), mx, my, depth + 1);
        cubic(mx, my, Math.floor(bx / 4), Math.floor(by / 4),
                Math.floor((x2 + x3) / 2), Math.floor((y2 + y3) / 2), x3, y3, depth + 1);
    }
}
