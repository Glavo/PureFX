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

package org.glavo.purefx.internal.prism.hal.vulkan;

import org.glavo.purefx.internal.prism.hal.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.vulkan.VkCall.*;
import static org.glavo.purefx.internal.prism.hal.vulkan.VkUtil.*;

/// A single mip with explicit access transitions. Swapchain images have no owned memory or view.
final class VkImage implements AutoCloseable {
    final VulkanDevice d;
    final int width, height, format, aspect;
    long image, view;
    private long memory;
    private int layout;
    private int uploadLeft, uploadTop, uploadRight, uploadBottom;

    VkImage(VulkanDevice d, int w, int h, int format, long borrowed) {
        this.d = d;
        width = w;
        height = h;
        this.format = format;
        image = borrowed;
        aspect = format == 129 || format == 130 ? 6 : 1;
    }

    VkImage(VulkanDevice d, int w, int h, int format, int samples, int usage) {
        this(d, w, h, format, 0L);
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_LONG);
            var info = struct(a, 88, 14);
            i(info, 20, 1);
            i(info, 24, format);
            i(info, 28, w);
            i(info, 32, h);
            for (int n = 36; n <= 44; n += 4)
                i(info, n, 1);
            i(info, 48, samples);
            i(info, 56, usage);
            d.check(d.vk.call(CREATE_IMAGE, d.handle, info, 0L, out));
            image = out.get(JAVA_LONG, 0);
            var req = a.allocate(24, 8);
            d.vk.call(IMAGE_REQUIREMENTS, d.handle, image, req);
            var alloc = struct(a, 32, 5);
            put(alloc, 16, req.get(JAVA_LONG, 0));
            i(alloc, 24, d.memoryType(req.get(JAVA_INT, 16), 1));
            d.check(d.vk.call(ALLOCATE_MEMORY, d.handle, alloc, 0L, out));
            memory = out.get(JAVA_LONG, 0);
            d.check(d.vk.call(BIND_IMAGE, d.handle, image, memory, 0L));

            var descriptor = struct(a, 80, 15);
            put(descriptor, 24, image);
            i(descriptor, 32, 1);
            i(descriptor, 36, format);
            if (format == 9)
                i(descriptor, 52, 3); // Glyph masks store alpha in red.
            range(descriptor, 56);
            d.check(d.vk.call(CREATE_VIEW, d.handle, descriptor, 0L, out));
            view = out.get(JAVA_LONG, 0);

            transition(7);
            var sub = a.allocate(20, 4);
            range(sub, 0);
            var clear = a.allocate(16, 4);
            if (aspect == 6)
                f(clear, 0, 1);
            d.vk.call(aspect == 1 ? CLEAR_COLOR : CLEAR_DEPTH, d.command(), image, 7, clear, 1, sub);
        } catch (RuntimeException | Error failure) {
            d.dispose(this::close);
            throw failure;
        }
    }

    private void range(MemorySegment data, int offset) {
        i(data, offset, aspect);
        i(data, offset + 8, 1);
        i(data, offset + 16, 1);
    }

    private static int access(int layout) {
        return switch (layout) {
            case 2 -> 0x180;
            case 3 -> 0x600;
            case 5 -> 0x20;
            case 6 -> 0x800;
            case 7 -> 0x1000;
            default -> 0;
        };
    }

    private static int stages(int layout) {
        return switch (layout) {
            case 2 -> 0x400; // Color attachment output
            case 3 -> 0x300; // Early and late fragment tests
            case 5 -> 0x88; // Vertex and fragment shader reads
            case 6, 7 -> 0x1000; // Transfer
            default -> 0x10000; // Undefined or presentation layout
        };
    }

    // Consecutive atlas writes need no transfer barrier when the new rectangle
    // misses the bounding box of all writes since the last transition.
    void prepareUpload(int x, int y, int w, int h) {
        if (uploadRight != 0 && (x >= uploadRight || y >= uploadBottom
                || x + w <= uploadLeft || y + h <= uploadTop)) {
            d.endPass();
            uploadLeft = Math.min(uploadLeft, x);
            uploadTop = Math.min(uploadTop, y);
            uploadRight = Math.max(uploadRight, x + w);
            uploadBottom = Math.max(uploadBottom, y + h);
        } else {
            transition(7);
            uploadLeft = x;
            uploadTop = y;
            uploadRight = x + w;
            uploadBottom = y + h;
        }
    }

    void transition(int next) {
        if (layout == 5 && next == 5)
            return;
        // Transfers must be outside the pass even if their layout is unchanged.
        d.endPass();
        if (layout == 6 && next == 6)
            return;
        try (var a = Arena.ofConfined()) {
            var barrier = struct(a, 72, 45);
            i(barrier, 16, access(layout));
            i(barrier, 20, access(next));
            i(barrier, 24, layout);
            i(barrier, 28, next);
            i(barrier, 32, -1);
            i(barrier, 36, -1);
            put(barrier, 40, image);
            range(barrier, 48);
            d.vk.cmdPipelineBarrier(d.command(), stages(layout), stages(next), 0, 0, 0L, 0, 0L, 1, barrier);
            uploadRight = 0;
            layout = next;
        }
    }

    static MemorySegment region(Arena a, long offset, int x, int y, int w, int h) {
        var region = a.allocate(56, 8);
        put(region, 0, offset);
        i(region, 16, 1);
        i(region, 28, 1);
        i(region, 32, x);
        i(region, 36, y);
        i(region, 44, w);
        i(region, 48, h);
        i(region, 52, 1);
        return region;
    }

    void copyTo(VkImage destination, int sx, int sy, int ex, int ey, int dx, int dy, int tx, int ty) {
        if (this == destination)
            throw new IllegalArgumentException("Image cannot be both source and destination");
        transition(6);
        destination.transition(7);
        try (var a = Arena.ofConfined()) {
            if (format == destination.format && ex - sx == tx - dx && ey - sy == ty - dy && ex > sx && ey > sy) {
                var copy = a.allocateFrom(JAVA_INT, 1, 0, 0, 1, sx, sy, 0, 1, 0, 0, 1, dx, dy, 0, ex - sx, ey - sy, 1);
                d.vk.cmdCopyImage(d.command(), image, 6, destination.image, 7, 1, copy);
            } else {
                var blit = a.allocateFrom(JAVA_INT, 1, 0, 0, 1, sx, sy, 0, ex, ey, 1,
                        1, 0, 0, 1, dx, dy, 0, tx, ty, 1);
                d.vk.call(BLIT, d.command(), image, 6, destination.image, 7, 1, blit, 0);
            }
        }
    }

    @Override
    public void close() {
        if (view != 0)
            d.vk.call(DESTROY_VIEW, d.handle, view, 0L);
        if (image != 0)
            d.vk.call(DESTROY_IMAGE, d.handle, image, 0L);
        if (memory != 0)
            d.vk.call(FREE_MEMORY, d.handle, memory, 0L);
        memory = image = view = 0;
    }
}
