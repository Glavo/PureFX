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

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

/// Shared client-side decorations for Wayland software buffers and GPU textures.
public final class WaylandCaption {
    private static final ValueLayout.OfInt BGRA = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private WaylandCaption() {}

    public static void paint(MemorySegment mapping, int width, int top) {
        for (int y = 0; y < top; y++) {
            int dy = y - top / 2;
            for (int x = 0; x < width; x++) {
                int button = (width - x - 1) / top;
                int dx = (width - x - 1) % top - top / 2;
                int r = Math.max(Math.abs(dx), Math.abs(dy));
                boolean ink = r <= top / 5 && switch (button) {
                    case 0 -> Math.abs(Math.abs(dx) - Math.abs(dy)) < Math.max(1, top / 20);
                    case 1 -> r >= top / 6;
                    case 2 -> dy >= 0 && dy <= top / 20;
                    default -> false;
                };
                int color = ink ? 0xfff0f0f0 : button == 0 ? 0xffa02c35 : 0xff333840;
                mapping.setAtIndex(BGRA, (long) y * width + x, color);
            }
        }
    }
}
