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

package org.glavo.purefx.internal.glass.xdg.internal.xcb;

import com.sun.javafx.image.PixelUtils;
import org.glavo.purefx.internal.glass.base.geometry.IntDamageRegion;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.JAVA_INT;

/// One-bit window coverage for X11 screens without alpha compositing.
@NotNullByDefault
final class XCBWindowShape {
    final int width;
    final int height;
    private final int stride;
    private final int[] mask;
    private final int[] colors;
    private boolean changed = true;

    XCBWindowShape(int width, int height) {
        this.width = width;
        this.height = height;
        stride = (width + 31) / 32;
        mask = new int[Math.multiplyExact(stride, height)];
        colors = new int[Math.multiplyExact(width, height)];
    }

    MemorySegment update(XCBAPI api, int window, MemorySegment pixels, IntDamageRegion damage) {
        for (var r : damage.rects()) {
            for (int y = r.y(); y < r.bottom(); y++) {
                for (int x = r.x(); x < r.right(); x++) {
                    int i = y * width + x;
                    int pixel = pixels.getAtIndex(JAVA_INT, i);
                    // Keep pixels at or above half coverage. Visible pixels need straight RGB.
                    int word = y * stride + (x >>> 5);
                    int bit = 1 << (x & 31);
                    boolean visible = (pixel >>> 24) >= 128;
                    int value = visible ? mask[word] | bit : mask[word] & ~bit;
                    if (value != mask[word]) {
                        mask[word] = value;
                        changed = true;
                    }
                    colors[i] = visible ? PixelUtils.PretoNonPre(pixel) : 0;
                }
            }
        }
        if (changed) {
            apply(api, window);
            changed = false;
        }
        return MemorySegment.ofArray(colors);
    }

    private void apply(XCBAPI api, int window) {
        int bitmap = api.id();
        int gc = api.id();
        api.request("create_pixmap", 1, bitmap, window, width, height);
        try (var arena = Arena.ofConfined()) {
            api.request("create_gc", gc, bitmap, 0, MemorySegment.NULL);
            int rowBytes = stride * 4;
            int limit = Math.max(1, api.maxBytes / rowBytes);
            var data = arena.allocateFrom(JAVA_INT, mask);
            for (int y = 0; y < height; y += limit) {
                int rows = Math.min(height - y, limit);
                api.request("put_image", 2, bitmap, gc, width, rows, 0, y, 0, 1,
                        rows * rowBytes, data.asSlice((long) y * rowBytes));
            }
            // ShapeMask sets the bounding shape independently of the input region.
            var request = arena.allocate(20, 4);
            request.set(JAVA_INT, 8, window);
            request.set(JAVA_INT, 16, bitmap);
            api.sendShape(arena, 2, request);
        } finally {
            api.request("free_gc", gc);
            api.request("free_pixmap", bitmap);
        }
    }
}
