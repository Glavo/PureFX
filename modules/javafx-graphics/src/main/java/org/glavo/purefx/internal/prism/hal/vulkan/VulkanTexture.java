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

import java.nio.ByteBuffer;
import java.util.Objects;

final class VulkanTexture implements PureGPUTexture {
    final VulkanDevice d;
    private final Format format;
    private final int samples;
    final VkImage color;
    private VkImage resolved, depth;
    private final long[] framebuffer = new long[2];
    private final boolean target;
    private boolean closed, dirty;

    VulkanTexture(VulkanDevice d, Format format, int width, int height, boolean target, int samples) {
        this.d = d;
        this.format = format;
        this.samples = samples;
        this.target = target;
        int type = switch (format) {
            case BGRA8 -> 44;
            case RGBA8 -> 37;
            case R8 -> 9;
            case RGBA32F -> 109;
            case DEPTH24_STENCIL8 -> d.depthFormat;
        };
        int usage = format == Format.DEPTH24_STENCIL8 ? 0x22 : 3 | (target ? 16 : 0) | (samples > 1 ? 0 : 4);
        color = new VkImage(d, width, height, type, samples, usage);
    }

    @Override
    public int width() {
        return color.width;
    }

    @Override
    public int height() {
        return color.height;
    }

    @Override
    public Format format() {
        return format;
    }

    @Override
    public int samples() {
        return samples;
    }

    void require(VulkanDevice device) {
        d.resources.checkOpen();
        if (closed || d != device)
            throw new IllegalStateException("Invalid Vulkan texture");
    }

    void bounds(int x, int y, int w, int h) {
        Objects.checkFromIndexSize(x, w, width());
        Objects.checkFromIndexSize(y, h, height());
    }

    @Override
    public void upload(int x, int y, int w, int h, ByteBuffer data, int stride) {
        require(d);
        bounds(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        if (color.aspect != 1 || samples > 1)
            throw new IllegalStateException("Invalid texture for upload");
        int row = w * (format == Format.RGBA32F ? 16 : format == Format.R8 ? 1 : 4);
        if (stride < row || (long) stride * (h - 1) + row > data.remaining())
            throw new IllegalArgumentException("Invalid row pitch");
        long cmd = d.command();
        color.prepareUpload(x, y, w, h);
        var ring = d.frame.instances;
        var stage = ring.reserve((long) row * h);
        var source = MemorySegment.ofBuffer(data);
        for (int r = 0; r < h; r++) {
            MemorySegment.copy(source, (long) r * stride, stage.pixels, ring.offset + (long) r * row, row);
        }
        try (var a = Arena.ofConfined()) {
            d.vk.cmdCopyBufferToImage(cmd, stage.handle, color.image, 7, 1, VkImage.region(a, ring.offset, x, y, w, h));
        }
    }

    VkImage readable() {
        require(d);
        if (samples == 1)
            return color;
        if (resolved == null)
            resolved = new VkImage(d, width(), height(), color.format, 1, 7);
        if (dirty) {
            color.transition(6);
            resolved.transition(7);
            try (var a = Arena.ofConfined()) {
                var resolve = a.allocateFrom(JAVA_INT, 1, 0, 0, 1, 0, 0, 0, 1, 0, 0, 1, 0, 0, 0, width(), height(), 1);
                d.vk.call(RESOLVE, d.command(), color.image, 6, resolved.image, 7, 1, resolve);
            }
            dirty = false;
        }
        return resolved;
    }

    void begin(boolean depthTest, Arena a) {
        require(d);
        if (!target || color.aspect != 1)
            throw new IllegalStateException("Missing Vulkan color attachment");
        if (depthTest && depth == null)
            depth = new VkImage(d, width(), height(), d.depthFormat, samples, 0x22);
        color.transition(2);
        if (depthTest)
            depth.transition(3);
        var key = new VulkanPipelines.Pass(color.format, samples, depthTest);
        long pass = d.pipelines.pass(key);
        int index = depthTest ? 1 : 0;
        if (framebuffer[index] == 0) {
            var info = struct(a, 64, 37);
            put(info, 24, pass);
            i(info, 32, index + 1);
            ptr(info, 40, a.allocateFrom(JAVA_LONG, color.view, depthTest ? depth.view : 0));
            i(info, 48, width());
            i(info, 52, height());
            i(info, 56, 1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_FRAMEBUFFER, d.handle, info, 0L, out));
            framebuffer[index] = out.get(JAVA_LONG, 0);
        }
        var begin = struct(a, 64, 43);
        put(begin, 16, pass);
        put(begin, 24, framebuffer[index]);
        i(begin, 40, width());
        i(begin, 44, height());
        d.vk.cmdBeginRenderPass(d.command(), begin, 0);
        dirty = true;
    }

    @Override
    public void close() {
        if (closed)
            return;
        d.resources.release(this);
        closed = true;
        d.dispose(() -> {
            for (long fb : framebuffer)
                if (fb != 0)
                    d.vk.call(DESTROY_FRAMEBUFFER, d.handle, fb, 0L);
            if (depth != null)
                depth.close();
            if (resolved != null)
                resolved.close();
            color.close();
        });
    }
}
