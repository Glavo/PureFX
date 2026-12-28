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

package org.glavo.purefx.internal.prism.hal.gl;

import org.glavo.purefx.internal.prism.hal.*;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Objects;

import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;
import static org.glavo.purefx.internal.prism.hal.PureGPUBuffer.Kind.*;
import static org.glavo.purefx.internal.prism.hal.PureGPUPipelineState.*;

final class GLCommandEncoder implements PureGPUCommandEncoder {
    private static final boolean DEBUG = Boolean.getBoolean("purefx.gl.debug");
    private final GLDevice device;
    private final GLBindings gl;
    private GLTexture target;
    private GLPipelineState pipeline;
    private boolean clipped;
    private int viewportX, viewportY, viewportWidth, viewportHeight;
    private boolean blendEnabled, depthEnabled, cullEnabled, outline;
    private GLESMultisampleCopy multisampleCopy;

    GLCommandEncoder(GLDevice device) {
        this.device = device;
        gl = device.gl;
    }

    void restoreTarget() {
        gl.bindFramebuffer(GL_FRAMEBUFFER, target == null ? 0 : target.drawFramebuffer());
        if (clipped)
            gl.enable(GL_SCISSOR_TEST);
        else
            gl.disable(GL_SCISSOR_TEST);
    }

    void restoreProgram() {
        gl.useProgram(pipeline == null ? 0 : pipeline.program);
    }

    void forget(GLPipelineState state) {
        if (pipeline == state) {
            pipeline = null;
            gl.useProgram(0);
        }
    }

    void forget(GLTexture texture) {
        if (target == texture)
            endRenderPass();
    }

    private void requireTarget() {
        device.resources.checkOpen();
        if (target == null)
            throw new IllegalStateException("Missing render pass");
    }

    @Override
    public void beginRenderPass(PureGPUTexture texture, boolean depth) {
        var next = (GLTexture) texture;
        next.require(device);
        gl.bindFramebuffer(GL_FRAMEBUFFER, next.drawFramebuffer());
        target = next;
        if (depth)
            target.ensureDepth();
        viewport(0, 0, target.width(), target.height());
        disableScissor();
    }

    @Override
    public void endRenderPass() {
        device.resources.checkOpen();
        gl.bindFramebuffer(GL_FRAMEBUFFER, 0);
        target = null;
        disableScissor();
    }

    @Override
    public void viewport(int x, int y, int w, int h) {
        requireTarget();
        gl.viewport(x, y, w, h);
        viewportX = x;
        viewportY = y;
        viewportWidth = w;
        viewportHeight = h;
    }

    @Override
    public void scissor(int x, int y, int w, int h) {
        device.resources.checkOpen();
        gl.scissor(x, y, Math.max(0, w), Math.max(0, h));
        gl.enable(GL_SCISSOR_TEST);
        clipped = true;
    }

    @Override
    public void disableScissor() {
        device.resources.checkOpen();
        gl.disable(GL_SCISSOR_TEST);
        clipped = false;
    }

    @Override
    public void clear(float r, float g, float b, float a, boolean depth) {
        requireTarget();
        if (depth) {
            target.ensureDepth();
            gl.depthMask(true);
        }
        gl.clearColor(r, g, b, a);
        gl.clear(GL_COLOR_BUFFER_BIT | (depth ? GL_DEPTH_BUFFER_BIT : 0));
        target.dirty = true;
    }

    @Override
    public void bindPipeline(PureGPUPipelineState state, Blend blend, boolean depth,
            Cull cull, boolean wireframe) {
        var next = (GLPipelineState) state;
        next.require(device);
        if (pipeline != next) {
            pipeline = next;
            gl.useProgram(next.program);
        }
        blendEnabled = blend != Blend.SRC;
        depthEnabled = depth;
        cullEnabled = cull != Cull.NONE;
        outline = wireframe && device.info.gles();
        switch (blend) {
            case SRC -> gl.disable(GL_BLEND);
            case CLEAR -> blend(GL_ZERO, GL_ZERO);
            case SRC_OVER -> blend(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            case DST_OUT -> blend(GL_ZERO, GL_ONE_MINUS_SRC_ALPHA);
            case ADD -> blend(GL_ONE, GL_ONE);
            case SRC_IN -> blend(GL_DST_ALPHA, GL_ZERO);
            case DST_IN -> blend(GL_ZERO, GL_SRC_ALPHA);
        }
        if (depth) {
            requireTarget();
            target.ensureDepth();
            gl.enable(GL_DEPTH_TEST);
        } else
            gl.disable(GL_DEPTH_TEST);
        if (cull == Cull.NONE)
            gl.disable(GL_CULL_FACE);
        else {
            gl.enable(GL_CULL_FACE);
            gl.cullFace(cull == Cull.BACK ? GL_BACK : GL_FRONT);
        }
        if (!device.info.gles())
            gl.polygonMode(GL_FRONT_AND_BACK, wireframe ? GL_LINE : GL_FILL);
    }

    private void blend(int src, int dst) {
        gl.enable(GL_BLEND);
        gl.blendFuncSeparate(src, dst, src, dst);
    }

    @Override
    public void bindTexture(int unit, PureGPUTexture texture, boolean linear, boolean repeat) {
        device.resources.checkOpen();
        Objects.checkIndex(unit, GLTexture.TRANSFER_UNIT);
        var image = (GLTexture) texture;
        if (image != null) {
            image.require(device);
            if (image.samples() > 1 && image.dirty) {
                try {
                    image.readFramebuffer();
                } finally {
                    restoreTarget();
                }
            }
        }
        gl.activeTexture(GL_TEXTURE0 + unit);
        gl.bindTexture(GL_TEXTURE_2D, image == null ? 0 : image.name);
        gl.bindSampler(unit, device.samplers[(linear ? 1 : 0) | (repeat ? 2 : 0)]);
    }

    @Override
    public void bindUniform(int slot, PureGPUBuffer buffer) {
        device.resources.checkOpen();
        Objects.checkIndex(slot, 2);
        int name = buffer == null ? 0 : ((GLBuffer) buffer).handle(device, UNIFORM);
        gl.bindBufferBase(GL_UNIFORM_BUFFER, slot, name);
    }

    @Override
    public void drawIndexed(PureGPUBuffer vertices, PureGPUBuffer indices, int offset,
            int count, boolean index32) {
        requireTarget();
        if (pipeline == null)
            throw new IllegalStateException("Missing pipeline");
        int vbo = ((GLBuffer) vertices).handle(device, VERTEX);
        int ibo = ((GLBuffer) indices).handle(device, INDEX);
        int itemSize = index32 ? 4 : 2;
        Objects.checkFromIndexSize(offset, Math.multiplyExact(count, itemSize), ((GLBuffer) indices).size);
        if (offset % itemSize != 0)
            throw new IllegalArgumentException("Misaligned index offset");

        bindGeometry(pipeline.layout(), vbo, ibo);
        int type = index32 ? GL_UNSIGNED_INT : GL_UNSIGNED_SHORT;
        if (outline) {
            // GLES has no polygon mode. Render triangle edges as line loops.
            for (int i = 0; i + 2 < count; i += 3) {
                gl.drawElements(GL_LINE_LOOP, 3, type, offset + i * itemSize);
            }
        } else
            gl.drawElements(GL_TRIANGLES, count, type, offset);
        if (DEBUG)
            device.checkError("Draw indexed");
        target.dirty = true;
    }

    void bindGeometry(Layout layout, int vbo, int ibo) {
        gl.bindVertexArray(device.vaos[layout.ordinal()]);
        gl.bindBuffer(GL_ARRAY_BUFFER, vbo);
        gl.bindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
        if (layout == Layout.QUAD) {
            gl.vertexAttribPointer(0, 3, GL_FLOAT, false, 32, 0);
            gl.vertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, 32, 12);
            gl.vertexAttribPointer(2, 2, GL_FLOAT, false, 32, 16);
            gl.vertexAttribPointer(3, 2, GL_FLOAT, false, 32, 24);
        } else {
            gl.vertexAttribPointer(0, 3, GL_FLOAT, false, 36, 0);
            gl.vertexAttribPointer(1, 2, GL_FLOAT, false, 36, 12);
            gl.vertexAttribPointer(2, 4, GL_FLOAT, false, 36, 20);
        }
    }

    @Override
    public void blit(PureGPUTexture source, PureGPUTexture destination,
            int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1) {
        var src = (GLTexture) source;
        var dst = (GLTexture) destination;
        src.require(device);
        dst.require(device);
        try {
            gl.disable(GL_SCISSOR_TEST);
            gl.bindFramebuffer(GL_READ_FRAMEBUFFER, src.readFramebuffer());
            if (dst.samples() > 1 && device.info.gles()) {
                if (multisampleCopy == null)
                    multisampleCopy = new GLESMultisampleCopy(device);
                try {
                    multisampleCopy.copy(src, dst, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1);
                } finally {
                    if (blendEnabled)
                        gl.enable(GL_BLEND);
                    if (depthEnabled)
                        gl.enable(GL_DEPTH_TEST);
                    if (cullEnabled)
                        gl.enable(GL_CULL_FACE);
                    gl.viewport(viewportX, viewportY, viewportWidth, viewportHeight);
                    restoreProgram();
                }
            } else {
                gl.bindFramebuffer(GL_DRAW_FRAMEBUFFER, dst.drawFramebuffer());
                gl.blitFramebuffer(sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            }
            dst.dirty = true;
            if (DEBUG)
                device.checkError("Framebuffer blit");
        } finally {
            restoreTarget();
        }
    }

    @Override
    public void readback(PureGPUTexture source, int x, int y, int w, int h, ByteBuffer data, int stride) {
        var image = (GLTexture) source;
        image.require(device);
        image.checkRect(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        int bytes = Math.multiplyExact(w, 4);
        if (stride < bytes || data.remaining() < (long) stride * (h - 1) + bytes || data.isReadOnly())
            throw new IllegalArgumentException("Invalid readback destination");
        var destination = MemorySegment.ofBuffer(data);
        boolean swap = device.info.gles();
        boolean direct = !swap && destination.isNative() && stride == bytes;
        var pixels = direct ? destination : device.stage((long) bytes * h);
        try {
            gl.bindFramebuffer(GL_READ_FRAMEBUFFER, image.readFramebuffer());
            gl.readPixels(x, y, w, h, swap ? GL_RGBA : GL_BGRA, GL_UNSIGNED_BYTE, pixels);
            device.checkError("Read pixels");
            if (!direct)
                GLTexture.copyRows(pixels, bytes, destination, stride, bytes, h, swap);
        } finally {
            restoreTarget();
        }
    }

    @Override
    public void sync() {
        device.resources.checkOpen();
        gl.finish();
        device.checkError("Finish");
    }
}
