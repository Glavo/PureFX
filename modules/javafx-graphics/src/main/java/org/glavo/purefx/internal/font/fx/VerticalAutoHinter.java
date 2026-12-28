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
import org.glavo.purefx.internal.font.FontMetrics;

/// Fits horizontal stems and blue zones to device rows without changing glyph spacing.
final class VerticalAutoHinter {
    private final float[] anchors = new float[64];
    private int count;

    static Path2D fit(Path2D path, FontMetrics metrics, float ppem) {
        if (path.getNumCommands() == 0)
            return path;
        var hints = new VerticalAutoHinter();
        hints.add(0);
        float scale = ppem / metrics.unitsPerEm();
        if (metrics.capHeight() > 0)
            hints.add(-metrics.capHeight() * scale);
        if (metrics.xHeight() > 0)
            hints.add(-metrics.xHeight() * scale);

        var flat = new Path2D();
        flat.append(path.getPathIterator(null, 1f / 64), false);
        byte[] commands = flat.getCommandsNoClone();
        float[] points = flat.getFloatCoordsNoClone();
        int start = 0, end = 0;
        for (int i = 0; i < flat.getNumCommands(); i++) {
            if (commands[i] == PathIterator.SEG_MOVETO) {
                start = end;
                end += 2;
            } else {
                int next = commands[i] == PathIterator.SEG_CLOSE ? start : end;
                if (points[next + 1] == points[end - 1] && Math.abs(points[next] - points[end - 2]) >= .65f) {
                    hints.add(points[next + 1]);
                }
                if (next == end)
                    end += 2;
            }
        }
        var bounds = flat.getBounds();
        hints.add(bounds.getMinY());
        hints.add(bounds.getMaxY());
        for (int i = 1; i < end; i += 2)
            points[i] = hints.map(points[i]);
        return flat;
    }

    private void add(float value) {
        if (count == anchors.length || !Float.isFinite(value))
            return;
        int i = 0;
        while (i < count && anchors[i] < value)
            i++;
        if (i > 0 && Math.round(anchors[i - 1]) == Math.round(value)
                || i < count && Math.round(anchors[i]) == Math.round(value))
            return;
        System.arraycopy(anchors, i, anchors, i + 1, count++ - i);
        anchors[i] = value;
    }

    private float map(float y) {
        int i = 0;
        while (i < count && anchors[i] < y)
            i++;
        if (i == 0 || i == count) {
            float a = anchors[i == 0 ? 0 : i - 1];
            return y + (Math.round(a) - a);
        }
        float a = anchors[i - 1], b = anchors[i];
        return Math.round(a) + (y - a) / (b - a) * (Math.round(b) - Math.round(a));
    }
}
