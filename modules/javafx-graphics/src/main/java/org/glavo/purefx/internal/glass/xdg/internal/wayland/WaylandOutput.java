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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.DisplayInfo;
import java.lang.foreign.MemorySegment;
import static org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandHost.*;

/// Accumulates one atomic wl_output update.
@NotNullByDefault
final class WaylandOutput {
    /// Registry global.
    private final int id;

    /// Screen label.
    private String name;

    /// Compositor position, current pixel mode and transform.
    private int x, y, w, h, transform;

    /// Logical pixel ratio.
    private int scale = 1;

    /// Starts before the first geometry event.
    WaylandOutput(int id) {
        this.id = id;
        name = "Output " + id;
    }

    /// Ignores non-current modes.
    void event(int op, MemorySegment a) {
        switch (op) {
            case 0 -> {
                x = number(a, 0);
                y = number(a, 1);
                name = string(a, 6);
                transform = number(a, 7);
            }
            case 1 -> {
                if ((number(a, 0) & 1) != 0) {
                    w = number(a, 1);
                    h = number(a, 2);
                }
            }
            case 3 -> scale = Math.max(1, number(a, 0));
            case 4 -> name = string(a, 0);
        }
    }

    /// Rotated modes exchange the two dimensions.
    @Nullable
    DisplayInfo info() {
        if (w <= 0 || h <= 0)
            return null;
        int width = (transform & 1) == 0 ? w : h;
        int height = (transform & 1) == 0 ? h : w;
        var r = new Rect(x, y, (float) width / scale, (float) height / scale);
        return new DisplayInfo(Integer.toUnsignedLong(id), name, false, r, r,
                new IntRect(x * scale, y * scale, width, height), scale);
    }
}
