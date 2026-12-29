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
import static org.glavo.purefx.internal.prism.hal.HALPipelineState.*;

/// All work is ordered on one queue. Render passes end before image layout transitions.
final class VulkanEncoder implements HALCommandEncoder {
    private final VulkanDevice d;
    private final Arena scratchArena = Arena.ofAuto();
    private final MemorySegment writes = scratchArena.allocate(10 * 64, 8);
    private final MemorySegment infos = scratchArena.allocate(10 * 24, 8);
    private final MemorySegment viewportSeg = scratchArena.allocate(24, 4);
    private final MemorySegment scissorSeg = scratchArena.allocate(16, 4);
    private final MemorySegment clearAttachments = scratchArena.allocate(48, 4);
    private final MemorySegment clearRect = scratchArena.allocate(24, 4);
    private final MemorySegment setSeg = scratchArena.allocate(JAVA_LONG);
    private final MemorySegment vbHandleSeg = scratchArena.allocate(JAVA_LONG);
    private final MemorySegment vbOffsetSeg = scratchArena.allocate(JAVA_LONG);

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

    private long recordedCmd;
    private long recordedPipeline;
    private int recordedVx = -1, recordedVy, recordedVw, recordedVh;
    private int recordedLeft = -1, recordedTop, recordedRight, recordedBottom;
    private long recordedIbHandle = -1, recordedIbOffset = -1;
    private int recordedIbType = -1;

    private VulkanBuffer copyVb, copyIb, copyUb;
    private VulkanProgram copyShader;
    private VulkanEncoder copyEncoder;
    private ByteBuffer copyData;

    VulkanEncoder(VulkanDevice d) {
        this.d = d;
        i(clearAttachments, 0, 1);
        i(clearAttachments, 24, 2);
        f(clearAttachments, 32, 1);
        i(clearRect, 16, 0);
        i(clearRect, 20, 1);
    }

    void resetRecordedState() {
        recordedCmd = 0;
        recordedPipeline = 0;
        recordedVx = -1;
        recordedLeft = -1;
        recordedIbHandle = -1;
        recordedIbOffset = -1;
        recordedIbType = -1;
    }

    @Override
    public void beginRenderPass(HALTexture texture, boolean depth) {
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
        f(clearAttachments, 8, red);
        f(clearAttachments, 12, green);
        f(clearAttachments, 16, blue);
        f(clearAttachments, 20, alpha);
        i(clearRect, 0, left);
        i(clearRect, 4, top);
        i(clearRect, 8, right - left);
        i(clearRect, 12, bottom - top);
        d.beginPass(target, depth, scratchArena);
        d.vk.cmdClearAttachments(d.frame.cmd, depth ? 2 : 1, clearAttachments, 1, clearRect);
    }

    @Override
    public void bindPipeline(HALPipelineState pipeline, Blend blend, boolean depthTest,
            Cull cull, boolean wireframe) {
        program = (VulkanProgram) pipeline;
        this.blend = blend;
        this.depth = depthTest;
        this.cull = cull;
        this.wireframe = wireframe;
    }

    @Override
    public void bindTexture(int unit, HALTexture texture, boolean linear, boolean repeat) {
        images[unit] = (VulkanTexture) texture;
        samplers[unit] = (linear ? 1 : 0) | (repeat ? 2 : 0);
    }

    @Override
    public void bindUniform(int slot, HALBuffer buffer) {
        uniforms[slot] = (VulkanBuffer) buffer;
    }

    private MemorySegment infoSlot(int binding, long v0, long v1, long v2) {
        var slot = infos.asSlice(binding * 24L, 24);
        slot.set(JAVA_LONG, 0, v0);
        slot.set(JAVA_LONG, 8, v1);
        slot.set(JAVA_LONG, 16, v2);
        return slot;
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

    private long descriptors() {
        long set = d.frame.descriptor();
        for (int slot = 0; slot < 2; slot++) {
            var ub = slot == 1 && program.fragmentSize == 0 ? uniforms[0] : uniforms[slot];
            int minSize = slot == 1 ? program.fragmentSize : program.layout() == Layout.QUAD ? 64 : 192;
            if (ub == null || ub.size < minSize)
                throw new IllegalArgumentException("Missing uniform buffer " + slot);
            ub.stage(d, HALBuffer.Kind.UNIFORM, ub == uniforms[0]);
            write(writes, set, slot, 6, infoSlot(slot, ub.handle, ub.offset, ub.size));
        }
        for (int slot = 0; slot < 4; slot++) {
            var texture = slot < program.samplers.size() && !program.samplers.get(slot).isEmpty() ? images[slot] : null;
            if (texture == null) {
                if (transparent == null) {
                    transparent = (VulkanTexture) d.createTexture(HALTexture.Format.BGRA8, 1, 1, false, 1);
                }
                texture = transparent;
            }
            texture.require(d);
            var sampled = texture.readable();
            if (sampled == target.color)
                throw new IllegalStateException("Vulkan attachment feedback loop");
            sampled.transition(5);
            int imageBinding = 2 + slot * 2;
            int samplerBinding = 3 + slot * 2;
            write(writes, set, imageBinding, 2, infoSlot(imageBinding, 0, sampled.view, 5));
            write(writes, set, samplerBinding, 0, infoSlot(samplerBinding, d.pipelines.samplers[samplers[slot]], 0, 0));
        }
        d.vk.updateDescriptorSets(d.handle, 10, writes, 0, 0L);
        return set;
    }

    @Override
    public void drawIndexed(HALBuffer vertices, HALBuffer indices, int offset, int count, boolean index32) {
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
        long cmd = d.command();
        long set = descriptors();
        v.stage(d, HALBuffer.Kind.VERTEX, false);
        ix.stage(d, HALBuffer.Kind.INDEX, false);
        long pipeline = d.pipelines.pipeline(program, new VulkanPipelines.Pass(target.color.format,
                target.samples(), depth), blend, cull, depth, wireframe);
        d.beginPass(target, depth, scratchArena);
        if (recordedCmd != cmd) {
            resetRecordedState();
            recordedCmd = cmd;
        }
        if (recordedVx != x || recordedVy != y || recordedVw != width || recordedVh != height) {
            f(viewportSeg, 0, x);
            f(viewportSeg, 4, y);
            f(viewportSeg, 8, width);
            f(viewportSeg, 12, height);
            f(viewportSeg, 16, 0);
            f(viewportSeg, 20, 1);
            d.vk.cmdSetViewport(cmd, 0, 1, viewportSeg);
            recordedVx = x;
            recordedVy = y;
            recordedVw = width;
            recordedVh = height;
        }
        int sw = right - left;
        int sh = bottom - top;
        if (recordedLeft != left || recordedTop != top || recordedRight != sw || recordedBottom != sh) {
            i(scissorSeg, 0, left);
            i(scissorSeg, 4, top);
            i(scissorSeg, 8, sw);
            i(scissorSeg, 12, sh);
            d.vk.cmdSetScissor(cmd, 0, 1, scissorSeg);
            recordedLeft = left;
            recordedTop = top;
            recordedRight = sw;
            recordedBottom = sh;
        }
        if (recordedPipeline != pipeline) {
            d.vk.cmdBindPipeline(cmd, 0, pipeline);
            recordedPipeline = pipeline;
        }
        setSeg.set(JAVA_LONG, 0, set);
        d.vk.cmdBindDescriptorSets(cmd, 0, d.pipelines.layout, 0, 1, setSeg, 0, MemorySegment.NULL);
        vbHandleSeg.set(JAVA_LONG, 0, v.handle);
        vbOffsetSeg.set(JAVA_LONG, 0, v.offset);
        d.vk.cmdBindVertexBuffers(cmd, 0, 1, vbHandleSeg, vbOffsetSeg);
        long ibOffset = ix.offset + offset;
        int ibType = index32 ? 1 : 0;
        if (recordedIbHandle != ix.handle || recordedIbOffset != ibOffset || recordedIbType != ibType) {
            d.vk.cmdBindIndexBuffer(cmd, ix.handle, ibOffset, ibType);
            recordedIbHandle = ix.handle;
            recordedIbOffset = ibOffset;
            recordedIbType = ibType;
        }
        d.vk.cmdDrawIndexed(cmd, count, 1, 0, 0, 0);
    }

    @Override
    public void blit(HALTexture source, HALTexture destination, int sx, int sy, int ex, int ey,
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
        if (copyEncoder == null) {
            copyEncoder = new VulkanEncoder(d);
            copyVb = (VulkanBuffer) d.createBuffer(HALBuffer.Kind.VERTEX, 128);
            copyIb = (VulkanBuffer) d.createBuffer(HALBuffer.Kind.INDEX, 12);
            copyUb = (VulkanBuffer) d.createBuffer(HALBuffer.Kind.UNIFORM, 64);
            copyShader = (VulkanProgram) d.createPipeline("PrismVertex", "Solid_TextureRGB", Layout.QUAD);
            copyData = ByteBuffer.allocate(128).order(ByteOrder.nativeOrder());
            copyData.clear().asShortBuffer().put(new short[] { 0, 1, 2, 1, 3, 2 });
            copyIb.upload(copyData.limit(12));
            copyData.clear();
            for (int k = 0; k < 16; k++)
                copyData.putFloat(k % 5 == 0 ? 1 : 0);
            copyUb.upload(copyData.flip());
        }
        copyData.clear();
        for (int k = 0; k < 4; k++) {
            copyData.putFloat((k % 2 == 0 ? dx : tx) * 2f / dst.width() - 1);
            copyData.putFloat((k < 2 ? dy : ty) * 2f / dst.height() - 1).putFloat(0).putInt(-1);
            copyData.putFloat((k % 2 == 0 ? sx : ex) / (float) src.width());
            copyData.putFloat((k < 2 ? sy : ey) / (float) src.height()).putLong(0);
        }
        copyVb.upload(copyData.flip());
        copyEncoder.beginRenderPass(dst, false);
        copyEncoder.bindPipeline(copyShader, Blend.SRC, false, Cull.NONE, false);
        copyEncoder.bindUniform(0, copyUb);
        copyEncoder.bindTexture(0, src, false, false);
        copyEncoder.drawIndexed(copyVb, copyIb, 0, 6, false);
        copyEncoder.endRenderPass();
        resetRecordedState();
    }

    @Override
    public void readback(HALTexture source, int x, int y, int w, int h, ByteBuffer data, int stride) {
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
