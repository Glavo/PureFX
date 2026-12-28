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
import java.nio.ByteOrder;
import java.util.Objects;
import static org.glavo.purefx.internal.prism.hal.PureGPUPipelineState.*;

/// All work is ordered on one queue. Render passes end before image layout transitions.
final class VulkanEncoder implements PureGPUCommandEncoder {
    private final VulkanDevice d;
    private VulkanTexture target;
    private int x, y, width, height;
    private int left, top, right, bottom;
    private final VulkanTexture[] images = new VulkanTexture[4];
    private final int[] samplers = new int[4];
    private final VulkanBuffer[] uniforms = new VulkanBuffer[2];
    private VulkanProgram program;
    private Blend blend;
    private Cull cull;
    private boolean depth, wireframe;
    private VulkanTexture transparent;

    VulkanEncoder(VulkanDevice d) {
        this.d = d;
    }

    @Override
    public void beginRenderPass(PureGPUTexture texture, boolean depth) {
        target = (VulkanTexture) texture;
        target.require(d);
        this.depth = depth;
        viewport(0, 0, target.width(), target.height());
        disableScissor();
    }

    @Override
    public void endRenderPass() {
        d.endPass();
        target = null;
    }

    @Override
    public void viewport(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    @Override
    public void scissor(int x, int y, int width, int height) {
        left = Math.max(x, 0);
        top = Math.max(y, 0);
        right = Math.min(target.width(), x + width);
        bottom = Math.min(target.height(), y + height);
    }

    @Override
    public void disableScissor() {
        scissor(0, 0, target.width(), target.height());
    }

    @Override
    public void clear(float red, float green, float blue, float alpha, boolean depth) {
        if (right <= left || bottom <= top)
            return;
        try (var a = Arena.ofConfined()) {
            var attachments = a.allocate(48, 4);
            i(attachments, 0, 1);
            f(attachments, 8, red);
            f(attachments, 12, green);
            f(attachments, 16, blue);
            f(attachments, 20, alpha);
            i(attachments, 24, 2);
            f(attachments, 32, 1);
            var rect = a.allocateFrom(JAVA_INT, left, top, right - left, bottom - top, 0, 1);
            d.beginPass(target, depth, a);
            d.vk.call(CLEAR_RECT, d.frame.cmd, depth ? 2 : 1, attachments, 1, rect);
        }
    }

    @Override
    public void bindPipeline(PureGPUPipelineState pipeline, Blend blend, boolean depthTest,
            Cull cull, boolean wireframe) {
        program = (VulkanProgram) pipeline;
        this.blend = blend;
        this.depth = depthTest;
        this.cull = cull;
        this.wireframe = wireframe;
    }

    @Override
    public void bindTexture(int unit, PureGPUTexture texture, boolean linear, boolean repeat) {
        images[unit] = (VulkanTexture) texture;
        samplers[unit] = (linear ? 1 : 0) | (repeat ? 2 : 0);
    }

    @Override
    public void bindUniform(int slot, PureGPUBuffer buffer) {
        uniforms[slot] = (VulkanBuffer) buffer;
    }

    private static void write(MemorySegment writes, long set, int binding, int type, MemorySegment info) {
        var entry = writes.asSlice(binding * 64L, 64);
        i(entry, 0, 35);
        put(entry, 16, set);
        i(entry, 24, binding);
        i(entry, 32, 1);
        i(entry, 36, type);
        ptr(entry, type == 6 ? 48 : 40, info);
    }

    private long descriptors(Arena a) {
        long set = d.frame.descriptor(a);
        var writes = a.allocate(10 * 64, 8);
        for (int slot = 0; slot < 2; slot++) {
            var ub = slot == 1 && program.fragmentSize == 0 ? uniforms[0] : uniforms[slot];
            int minSize = slot == 1 ? program.fragmentSize : program.layout() == Layout.QUAD ? 64 : 192;
            if (ub == null || ub.size < minSize)
                throw new IllegalArgumentException("Missing uniform buffer " + slot);
            ub.stage(d, PureGPUBuffer.Kind.UNIFORM, ub == uniforms[0]);
            write(writes, set, slot, 6, a.allocateFrom(JAVA_LONG, ub.handle, ub.offset, ub.size));
        }
        for (int slot = 0; slot < 4; slot++) {
            var texture = slot < program.samplers.size() && !program.samplers.get(slot).isEmpty() ? images[slot] : null;
            if (texture == null) {
                if (transparent == null) {
                    transparent = (VulkanTexture) d.createTexture(PureGPUTexture.Format.BGRA8, 1, 1, false, 1);
                }
                texture = transparent;
            }
            texture.require(d);
            var sampled = texture.readable();
            if (sampled == target.color)
                throw new IllegalStateException("Vulkan attachment feedback loop");
            sampled.transition(5);
            write(writes, set, 2 + slot * 2, 2, a.allocateFrom(JAVA_LONG, 0, sampled.view, 5));
            write(writes, set, 3 + slot * 2, 0, a.allocateFrom(JAVA_LONG, d.pipelines.samplers[samplers[slot]], 0, 0));
        }
        d.vk.updateDescriptorSets(d.handle, 10, writes, 0, 0L);
        return set;
    }

    @Override
    public void drawIndexed(PureGPUBuffer vertices, PureGPUBuffer indices, int offset, int count, boolean index32) {
        if (width <= 0 || height <= 0 || right <= left || bottom <= top || count == 0)
            return;
        if (program.device != d || program.closed)
            throw new IllegalStateException("Invalid Vulkan program");
        var v = (VulkanBuffer) vertices;
        var ix = (VulkanBuffer) indices;
        int size = index32 ? 4 : 2;
        Objects.checkFromIndexSize(offset, Math.multiplyExact(count, size), ix.size);
        if (offset % size != 0)
            throw new IllegalArgumentException("Unaligned index offset");
        try (var a = Arena.ofConfined()) {
            long cmd = d.command();
            long set = descriptors(a);
            v.stage(d, PureGPUBuffer.Kind.VERTEX, false);
            ix.stage(d, PureGPUBuffer.Kind.INDEX, false);
            long pipeline = d.pipelines.pipeline(program, new VulkanPipelines.Pass(target.color.format,
                    target.samples(), depth), blend, cull, depth, wireframe);
            d.beginPass(target, depth, a);
            d.vk.cmdSetViewport(cmd, 0, 1, a.allocateFrom(JAVA_FLOAT, x, y, width, height, 0, 1));
            d.vk.cmdSetScissor(cmd, 0, 1, a.allocateFrom(JAVA_INT, left, top, right - left, bottom - top));
            d.vk.cmdBindPipeline(cmd, 0, pipeline);
            d.vk.cmdBindDescriptorSets(cmd, 0, d.pipelines.layout, 0, 1, a.allocateFrom(JAVA_LONG, set), 0,
                    MemorySegment.NULL);
            d.vk.cmdBindVertexBuffers(cmd, 0, 1, a.allocateFrom(JAVA_LONG, v.handle),
                    a.allocateFrom(JAVA_LONG, v.offset));
            d.vk.cmdBindIndexBuffer(cmd, ix.handle, ix.offset + offset, index32 ? 1 : 0);
            d.vk.cmdDrawIndexed(cmd, count, 1, 0, 0, 0);
        }
    }

    @Override
    public void blit(PureGPUTexture source, PureGPUTexture destination, int sx, int sy, int ex, int ey,
            int dx, int dy, int tx, int ty) {
        var src = (VulkanTexture) source;
        var dst = (VulkanTexture) destination;
        src.require(d);
        dst.require(d);
        if (dst.samples() == 1)
            src.readable().copyTo(dst.color, sx, sy, ex, ey, dx, dy, tx, ty);
        else
            copyMultisample(src, dst, sx, sy, ex, ey, dx, dy, tx, ty);
    }

    /// vkCmdBlitImage cannot write a multisampled attachment. Rasterize a texture quad instead.
    private void copyMultisample(VulkanTexture src, VulkanTexture dst, int sx, int sy, int ex, int ey,
            int dx, int dy, int tx, int ty) {
        var copy = new VulkanEncoder(d);
        try (var vb = d.createBuffer(PureGPUBuffer.Kind.VERTEX, 128);
                var ib = d.createBuffer(PureGPUBuffer.Kind.INDEX, 12);
                var ub = d.createBuffer(PureGPUBuffer.Kind.UNIFORM, 64);
                var shader = d.createPipeline("PrismVertex", "Solid_TextureRGB", Layout.QUAD)) {
            var data = ByteBuffer.allocate(128).order(ByteOrder.nativeOrder());
            for (int k = 0; k < 4; k++) {
                data.putFloat((k % 2 == 0 ? dx : tx) * 2f / dst.width() - 1);
                data.putFloat((k < 2 ? dy : ty) * 2f / dst.height() - 1).putFloat(0).putInt(-1);
                data.putFloat((k % 2 == 0 ? sx : ex) / (float) src.width());
                data.putFloat((k < 2 ? sy : ey) / (float) src.height()).putLong(0);
            }
            vb.upload(data.flip());
            data.clear().asShortBuffer().put(new short[] { 0, 1, 2, 1, 3, 2 });
            ib.upload(data.limit(12));
            data.clear();
            for (int k = 0; k < 16; k++)
                data.putFloat(k % 5 == 0 ? 1 : 0);
            ub.upload(data.flip());
            copy.beginRenderPass(dst, false);
            copy.bindPipeline(shader, Blend.SRC, false, Cull.NONE, false);
            copy.bindUniform(0, ub);
            copy.bindTexture(0, src, false, false);
            copy.drawIndexed(vb, ib, 0, 6, false);
            if (copy.transparent != null)
                copy.transparent.close();
        }
    }

    @Override
    public void readback(PureGPUTexture source, int x, int y, int w, int h, ByteBuffer data, int stride) {
        var src = (VulkanTexture) source;
        src.require(d);
        src.bounds(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        int row = w * 4;
        if (stride < row || data.isReadOnly() || data.remaining() < (long) stride * (h - 1) + row)
            throw new IllegalArgumentException("Invalid readback pitch");
        var image = src.readable();
        if (image.format != 44 && image.format != 37)
            throw new IllegalArgumentException("Expected 8-bit RGBA or BGRA target");
        try (var a = Arena.ofConfined(); var staging = new MappedBuffer(d, (long) row * h, 2)) {
            image.transition(6);
            d.vk.cmdCopyImageToBuffer(d.command(), image.image, 6, staging.handle, 1, VkImage.region(a, 0, x, y, w, h));
            sync();
            var output = MemorySegment.ofBuffer(data);
            for (int line = 0; line < h; line++) {
                long pos = (long) stride * line;
                MemorySegment.copy(staging.pixels, (long) row * line, output, pos, row);
                if (image.format == 37) {
                    for (int col = 0; col < row; col += 4) {
                        byte r = output.get(JAVA_BYTE, pos + col);
                        output.set(JAVA_BYTE, pos + col, output.get(JAVA_BYTE, pos + col + 2));
                        output.set(JAVA_BYTE, pos + col + 2, r);
                    }
                }
            }
        }
    }

    @Override
    public void sync() {
        d.sync();
    }
}
