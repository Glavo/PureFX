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
import java.util.Arrays;
import java.util.Objects;

import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;
import static org.glavo.purefx.internal.prism.hal.HALBuffer.Kind.*;
import static org.glavo.purefx.internal.prism.hal.HALPipelineState.*;

final class GLCommandEncoder implements HALCommandEncoder {
    static final boolean DEBUG = Boolean.getBoolean("purefx.gl.debug");
    private final GLDevice device;
    private final GLBindings gl;
    private GLTexture target;
    private GLPipelineState pipeline;
    private boolean clipped;
    private int viewportX, viewportY, viewportWidth, viewportHeight;
    private boolean blendEnabled, depthEnabled, cullEnabled, outline;
    private GLTextureCopy textureCopy;

    private int boundProgram = -1;
    private int boundBlendMode = -1;
    private int boundDepthMode = -1;
    private int boundCullMode = -1;
    private int boundPolygonMode = -1;
    private int boundViewportX = -1, boundViewportY, boundViewportW, boundViewportH;
    private int boundScissorMode = -1;
    private int boundScissorX, boundScissorY, boundScissorW, boundScissorH;
    private int boundVao = -1;
    private final int[] vaoVbo = { -1, -1 };
    private final int[] vaoIbo = { -1, -1 };
    private final int[] boundTex = new int[GLTexture.TRANSFER_UNIT];
    private final int[] boundSampler = new int[GLTexture.TRANSFER_UNIT];
    private final int[] boundUbo = { -1, -1 };
    private int activeUnit = -1;

    GLCommandEncoder(GLDevice device) {
        this.device = device;
        gl = device.gl;
        invalidateState();
    }

    void invalidateState() {
        boundProgram = -1;
        boundBlendMode = -1;
        boundDepthMode = -1;
        boundCullMode = -1;
        boundPolygonMode = -1;
        boundViewportX = -1;
        boundScissorMode = -1;
        boundVao = -1;
        Arrays.fill(vaoVbo, -1);
        Arrays.fill(vaoIbo, -1);
        Arrays.fill(boundTex, -1);
        Arrays.fill(boundSampler, -1);
        Arrays.fill(boundUbo, -1);
        activeUnit = -1;
    }

    void invalidateScissor() {
        boundScissorMode = -1;
    }

    void invalidateActiveUnit() {
        activeUnit = -1;
    }

    void forgetBuffer(int name) {
        for (int i = 0; i < vaoVbo.length; i++) {
            if (vaoVbo[i] == name)
                vaoVbo[i] = -1;
            if (vaoIbo[i] == name)
                vaoIbo[i] = -1;
        }
        for (int i = 0; i < boundUbo.length; i++) {
            if (boundUbo[i] == name)
                boundUbo[i] = -1;
        }
    }

    void forgetTexture(int name) {
        for (int i = 0; i < boundTex.length; i++) {
            if (boundTex[i] == name)
                boundTex[i] = -1;
        }
    }

    void restoreTarget() {
        gl.bindFramebuffer(GL_FRAMEBUFFER, target == null ? 0 : target.drawFramebuffer());
        int want = clipped ? 1 : 0;
        if (boundScissorMode != want) {
            if (clipped)
                gl.enable(GL_SCISSOR_TEST);
            else
                gl.disable(GL_SCISSOR_TEST);
            boundScissorMode = want;
        }
    }

    void restoreProgram() {
        int next = pipeline == null ? 0 : pipeline.program;
        gl.useProgram(next);
        boundProgram = next;
    }

    void forget(GLPipelineState state) {
        if (pipeline == state) {
            pipeline = null;
            gl.useProgram(0);
            boundProgram = 0;
        }
    }

    void forget(GLTexture texture) {
        forgetTexture(texture.name);
        if (target == texture)
            endRenderPass();
    }

    private void requireTarget() {
        device.resources.checkOpen();
        if (target == null)
            throw new IllegalStateException("Missing render pass");
    }

    @Override
    public void beginRenderPass(HALTexture texture, boolean depth) {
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
        viewportX = x;
        viewportY = y;
        viewportWidth = w;
        viewportHeight = h;
        if (boundViewportX == x && boundViewportY == y && boundViewportW == w && boundViewportH == h)
            return;
        gl.viewport(x, y, w, h);
        boundViewportX = x;
        boundViewportY = y;
        boundViewportW = w;
        boundViewportH = h;
    }

    @Override
    public void scissor(int x, int y, int w, int h) {
        device.resources.checkOpen();
        int cw = Math.max(0, w);
        int ch = Math.max(0, h);
        if (boundScissorMode != 1 || boundScissorX != x || boundScissorY != y
                || boundScissorW != cw || boundScissorH != ch) {
            gl.scissor(x, y, cw, ch);
            boundScissorX = x;
            boundScissorY = y;
            boundScissorW = cw;
            boundScissorH = ch;
        }
        if (boundScissorMode != 1) {
            gl.enable(GL_SCISSOR_TEST);
            boundScissorMode = 1;
        }
        clipped = true;
    }

    @Override
    public void disableScissor() {
        device.resources.checkOpen();
        if (boundScissorMode != 0) {
            gl.disable(GL_SCISSOR_TEST);
            boundScissorMode = 0;
        }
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
    public void bindPipeline(HALPipelineState state, Blend blend, boolean depth,
            Cull cull, boolean wireframe) {
        var next = (GLPipelineState) state;
        next.require(device);
        if (pipeline != next || boundProgram != next.program) {
            pipeline = next;
            boundProgram = next.program;
            gl.useProgram(next.program);
        }
        blendEnabled = blend != Blend.SRC;
        depthEnabled = depth;
        cullEnabled = cull != Cull.NONE;
        outline = wireframe && device.info.gles();
        int blendOrdinal = blend.ordinal();
        if (boundBlendMode != blendOrdinal) {
            switch (blend) {
                case SRC -> gl.disable(GL_BLEND);
                case CLEAR -> blend(GL_ZERO, GL_ZERO);
                case SRC_OVER -> blend(GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
                case DST_OUT -> blend(GL_ZERO, GL_ONE_MINUS_SRC_ALPHA);
                case ADD -> blend(GL_ONE, GL_ONE);
                case SRC_IN -> blend(GL_DST_ALPHA, GL_ZERO);
                case DST_IN -> blend(GL_ZERO, GL_SRC_ALPHA);
            }
            boundBlendMode = blendOrdinal;
        }
        int wantDepth = depth ? 1 : 0;
        if (depth) {
            requireTarget();
            target.ensureDepth();
        }
        if (boundDepthMode != wantDepth) {
            if (depth)
                gl.enable(GL_DEPTH_TEST);
            else
                gl.disable(GL_DEPTH_TEST);
            boundDepthMode = wantDepth;
        }
        int wantCull = cull.ordinal();
        if (boundCullMode != wantCull) {
            if (cull == Cull.NONE) {
                gl.disable(GL_CULL_FACE);
            } else {
                if (boundCullMode < 0 || boundCullMode == Cull.NONE.ordinal())
                    gl.enable(GL_CULL_FACE);
                gl.cullFace(cull == Cull.BACK ? GL_BACK : GL_FRONT);
            }
            boundCullMode = wantCull;
        }
        if (!device.info.gles()) {
            int wantPoly = wireframe ? 1 : 0;
            if (boundPolygonMode != wantPoly) {
                gl.polygonMode(GL_FRONT_AND_BACK, wireframe ? GL_LINE : GL_FILL);
                boundPolygonMode = wantPoly;
            }
        }
    }

    private void blend(int src, int dst) {
        if (boundBlendMode < 0 || boundBlendMode == Blend.SRC.ordinal())
            gl.enable(GL_BLEND);
        gl.blendFuncSeparate(src, dst, src, dst);
    }

    @Override
    public void bindTexture(int unit, HALTexture texture, boolean linear, boolean repeat) {
        device.resources.checkOpen();
        Objects.checkIndex(unit, device.transferUnit);
        var image = (GLTexture) texture;
        if (image != null) {
            image.require(device);
            if (image.samples() > 1 && image.dirty) {
                try {
                    image.readFramebuffer();
                } finally {
                    boundScissorMode = -1;
                    restoreTarget();
                }
            }
        }
        int name = image == null ? 0 : image.name;
        int sampler = (linear ? 1 : 0) | (repeat ? 2 : 0);
        if (boundTex[unit] == name && boundSampler[unit] == sampler && gl.profile.modern)
            return;
        if (boundTex[unit] != name || !gl.profile.modern) {
            if (activeUnit != unit) {
                gl.activeTexture(GL_TEXTURE0 + unit);
                activeUnit = unit;
            }
            if (boundTex[unit] != name) {
                gl.bindTexture(GL_TEXTURE_2D, name);
                boundTex[unit] = name;
            }
        }
        if (!gl.profile.modern) {
            if (image != null)
                image.sampling(linear, repeat);
        } else if (boundSampler[unit] != sampler) {
            gl.bindSampler(unit, device.samplers[sampler]);
            boundSampler[unit] = sampler;
        }
    }

    @Override
    public void bindUniform(int slot, HALBuffer buffer) {
        device.resources.checkOpen();
        Objects.checkIndex(slot, 2);
        if (!gl.profile.uniformBlocks) {
            if (buffer != null)
                pipeline.uniforms.bind(device, slot, (GLBuffer) buffer);
            return;
        }
        int name = buffer == null ? 0 : ((GLBuffer) buffer).handle(device, UNIFORM);
        if (boundUbo[slot] == name)
            return;
        gl.bindBufferBase(GL_UNIFORM_BUFFER, slot, name);
        boundUbo[slot] = name;
    }

    @Override
    public void drawIndexed(HALBuffer vertices, HALBuffer indices, int offset,
            int count, boolean index32) {
        requireTarget();
        if (pipeline == null)
            throw new IllegalStateException("Missing pipeline");
        int vbo = ((GLBuffer) vertices).handle(device, VERTEX);
        int ibo = ((GLBuffer) indices).handle(device, INDEX);
        if (index32 && !device.index32)
            throw new UnsupportedOperationException("32-bit indices require GL_OES_element_index_uint");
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
        int slot = layout.ordinal();
        if (!gl.profile.hasGL3()) {
            if (boundVao != slot) {
                for (int i = 0; i < 3; i++)
                    gl.enableVertexAttribArray(i);
                if (layout == Layout.QUAD)
                    gl.enableVertexAttribArray(3);
                else
                    gl.disableVertexAttribArray(3);
                vaoVbo[slot] = vaoIbo[slot] = -1;
                boundVao = slot;
            }
        } else if (boundVao != device.vaos[slot]) {
            gl.bindVertexArray(device.vaos[slot]);
            boundVao = device.vaos[slot];
        }
        if (vaoVbo[slot] != vbo) {
            gl.bindBuffer(GL_ARRAY_BUFFER, vbo);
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
            vaoVbo[slot] = vbo;
        }
        if (vaoIbo[slot] != ibo) {
            gl.bindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
            vaoIbo[slot] = ibo;
        }
    }

    @Override
    public void blit(HALTexture source, HALTexture destination,
            int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1) {
        var src = (GLTexture) source;
        var dst = (GLTexture) destination;
        src.require(device);
        dst.require(device);
        try {
            gl.disable(GL_SCISSOR_TEST);
            boundScissorMode = -1;
            if (!gl.profile.hasGL3() || dst.samples() > 1 && device.info.gles()) {
                copy(src, dst.drawFramebuffer(), dst.width(), dst.height(), sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1);
            } else {
                gl.bindFramebuffer(GL_READ_FRAMEBUFFER, src.readFramebuffer());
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

    void copy(GLTexture source, int framebuffer, int width, int height,
            int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1) {
        if (source.samples() > 1)
            source.readFramebuffer();
        if (textureCopy == null)
            textureCopy = new GLTextureCopy(device);
        try {
            textureCopy.copy(source, framebuffer, width, height, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1);
        } finally {
            invalidateState();
            if (blendEnabled)
                gl.enable(GL_BLEND);
            if (depthEnabled)
                gl.enable(GL_DEPTH_TEST);
            if (cullEnabled)
                gl.enable(GL_CULL_FACE);
            gl.viewport(viewportX, viewportY, viewportWidth, viewportHeight);
            restoreProgram();
        }
    }

    @Override
    public void readback(HALTexture source, int x, int y, int w, int h, ByteBuffer data, int stride) {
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
        long stagedBytes = (long) bytes * h;
        try (var transientArena = !direct ? device.transientStagingArena(stagedBytes) : null) {
            var pixels = direct ? destination : device.stage(stagedBytes, transientArena);
            try {
                gl.bindFramebuffer(gl.profile.hasGL3() ? GL_READ_FRAMEBUFFER : GL_FRAMEBUFFER,
                        image.readFramebuffer());
                gl.readPixels(x, y, w, h, swap ? GL_RGBA : GL_BGRA, GL_UNSIGNED_BYTE, pixels);
                device.checkError("Read pixels");
                if (!direct)
                    GLTexture.copyRows(pixels, bytes, destination, stride, bytes, h, swap);
            } finally {
                restoreTarget();
            }
        }
    }

    @Override
    public void sync() {
        device.resources.checkOpen();
        gl.finish();
        device.checkError("Finish");
    }
}
