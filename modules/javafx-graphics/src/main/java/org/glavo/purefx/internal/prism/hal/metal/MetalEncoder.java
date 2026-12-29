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

package org.glavo.purefx.internal.prism.hal.metal;

import org.glavo.purefx.internal.prism.hal.*;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Objects;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.prism.hal.HALBuffer.Kind.*;
import static org.glavo.purefx.internal.prism.hal.HALPipelineState.*;
import static org.glavo.purefx.internal.prism.hal.metal.MetalCalls.*;

final class MetalEncoder implements HALCommandEncoder {
    private final MetalDevice device;
    private final Arena scratchArena = Arena.ofAuto();
    private final MemorySegment viewportSeg = scratchArena.allocate(48, 8);
    private final MemorySegment scissorSeg = scratchArena.allocate(32, 8);
    private final MemorySegment clearColorSeg = scratchArena.allocate(32, 8);
    private final MemorySegment transferFloats = scratchArena.allocate(16, 4);

    private final MetalBuffer[] uniforms = new MetalBuffer[2];
    private final MetalTexture[] images = new MetalTexture[4];
    private final int[] samplers = new int[4];
    private MemorySegment commands = NULL;
    private MemorySegment pass = NULL;
    private MetalTexture target;
    private MetalPipeline pipeline;
    private MetalPipeline copy, fill;
    private Blend blend;
    private Cull cull;
    private boolean depth, wireframe, passDepth;
    private int left, top, width, height;
    private int sx, sy, sw, sh;
    private boolean clipped;

    private MemorySegment boundState = NULL;
    private MemorySegment boundDepthState = NULL;
    private MemorySegment boundVbo = NULL;
    private long boundWinding = -1;
    private long boundCull = -1;
    private long boundFill = -1;
    private int boundVx = -1, boundVy, boundVw, boundVh;
    private int boundSx = -1, boundSy, boundSw, boundSh;
    private final MemorySegment[] boundTex = { NULL, NULL, NULL, NULL };
    private final MemorySegment[] boundSampler = { NULL, NULL, NULL, NULL };

    MetalEncoder(MetalDevice device) {
        this.device = device;
    }

    private void resetPassState() {
        boundState = NULL;
        boundDepthState = NULL;
        boundVbo = NULL;
        boundWinding = -1;
        boundCull = -1;
        boundFill = -1;
        boundVx = -1;
        boundSx = -1;
        for (int i = 0; i < boundTex.length; i++) {
            boundTex[i] = NULL;
            boundSampler[i] = NULL;
        }
    }

    private MemorySegment commands() {
        device.resources.checkOpen();
        if (commands.address() == 0) {
            commands = require(ptr(ptr(device.queue, "commandBuffer"), "retain"), "command buffer");
        }
        return commands;
    }

    private void endPass() {
        if (pass.address() != 0) {
            send(pass, "endEncoding");
            release(pass);
            pass = NULL;
        }
        resetPassState();
    }

    MemorySegment blitEncoder() {
        endPass();
        return require(ptr(commands(), "blitCommandEncoder"), "blit encoder");
    }

    private void beginPass(MemorySegment image, MemorySegment multisample, MemorySegment z,
            MemorySegment clear, boolean clearDepth) {
        endPass();
        var desc = ptr(cls("MTLRenderPassDescriptor"), "renderPassDescriptor");
        var color = at(ptr(desc, "colorAttachments"), 0);
        if (multisample.address() != 0) {
            send(color, "setTexture:", multisample);
            send(color, "setResolveTexture:", image);
            property(color, "setStoreAction:", 3); // StoreAndMultisampleResolve
        } else {
            send(color, "setTexture:", image);
            property(color, "setStoreAction:", 1);
        }
        property(color, "setLoadAction:", clear.address() == 0 ? 1 : 2);
        if (clear.address() != 0)
            setClearColor(color, clear);
        passDepth = z.address() != 0;
        if (passDepth) {
            var attachment = ptr(desc, "depthAttachment");
            send(attachment, "setTexture:", z);
            property(attachment, "setLoadAction:", clearDepth ? 2 : 1);
            property(attachment, "setStoreAction:", 1);
            if (clearDepth)
                msg("vd", attachment, "setClearDepth:", 1.0);
        }
        pass = require(ptr(ptr(commands(), "renderCommandEncoderWithDescriptor:", desc), "retain"), "render encoder");
    }

    void initialize(MetalTexture texture) {
        clearColorSeg.set(JAVA_DOUBLE, 0, 0);
        clearColorSeg.set(JAVA_DOUBLE, 8, 0);
        clearColorSeg.set(JAVA_DOUBLE, 16, 0);
        clearColorSeg.set(JAVA_DOUBLE, 24, 0);
        beginPass(texture.image, texture.multisample, NULL, clearColorSeg, false);
        endPass();
    }

    @Override
    public void beginRenderPass(HALTexture next, boolean depth) {
        var image = (MetalTexture) next;
        image.check(device);
        if (!image.renderTarget || image.format() == HALTexture.Format.DEPTH24_STENCIL8)
            throw new IllegalArgumentException("Expected Metal color target");
        endPass();
        target = image;
        this.depth = depth;
        viewport(0, 0, image.width(), image.height());
        disableScissor();
    }

    @Override
    public void endRenderPass() {
        device.resources.checkOpen();
        endPass();
        target = null;
    }

    @Override
    public void viewport(int x, int y, int width, int height) {
        target.check(device);
        target.checkRect(x, y, width, height);
        this.left = x;
        this.top = y;
        this.width = width;
        this.height = height;
    }

    @Override
    public void scissor(int x, int y, int width, int height) {
        target.check(device);
        int w = target.width(), h = target.height();
        sx = Math.clamp(x, 0, w);
        sy = Math.clamp(y, 0, h);
        sw = Math.clamp((long) x + width, sx, w) - sx;
        sh = Math.clamp((long) y + height, sy, h) - sy;
        clipped = sx != 0 || sy != 0 || sw != w || sh != h;
    }

    @Override
    public void disableScissor() {
        device.resources.checkOpen();
        clipped = false;
    }

    private void region(int x, int y, int w, int h, boolean useClip) {
        if (boundVx != x || boundVy != y || boundVw != w || boundVh != h) {
            viewportSeg.set(JAVA_DOUBLE, 0, x);
            viewportSeg.set(JAVA_DOUBLE, 8, y);
            viewportSeg.set(JAVA_DOUBLE, 16, w);
            viewportSeg.set(JAVA_DOUBLE, 24, h);
            viewportSeg.set(JAVA_DOUBLE, 32, 0);
            viewportSeg.set(JAVA_DOUBLE, 40, 1);
            setViewport(pass, viewportSeg);
            boundVx = x;
            boundVy = y;
            boundVw = w;
            boundVh = h;
        }
        int cx = useClip ? sx : x;
        int cy = useClip ? sy : y;
        int cw = useClip ? sw : w;
        int ch = useClip ? sh : h;
        if (boundSx != cx || boundSy != cy || boundSw != cw || boundSh != ch) {
            scissorSeg.set(JAVA_LONG, 0, cx);
            scissorSeg.set(JAVA_LONG, 8, cy);
            scissorSeg.set(JAVA_LONG, 16, cw);
            scissorSeg.set(JAVA_LONG, 24, ch);
            setScissor(pass, scissorSeg);
            boundSx = cx;
            boundSy = cy;
            boundSw = cw;
            boundSh = ch;
        }
    }

    @Override
    public void clear(float red, float green, float blue, float alpha, boolean clearDepth) {
        target.check(device);
        if (clipped && (sw == 0 || sh == 0))
            return;
        try (var ignored = pool()) {
            var z = clearDepth || depth ? target.depth() : NULL;
            if (!clipped) {
                clearColorSeg.set(JAVA_DOUBLE, 0, red);
                clearColorSeg.set(JAVA_DOUBLE, 8, green);
                clearColorSeg.set(JAVA_DOUBLE, 16, blue);
                clearColorSeg.set(JAVA_DOUBLE, 24, alpha);
                beginPass(target.image, target.multisample, z, clearColorSeg, clearDepth);
                return;
            }
            if (fill == null)
                fill = device.resources.track(new MetalPipeline(device, "$vertex", "$transferClear", Layout.QUAD));
            var state = fill.state(target.pixelFormat, target.samples(), z.address() != 0, Blend.SRC);
            beginPass(target.image, target.multisample, z, NULL, false);
            setRenderPipelineState(pass, state);
            if (clearDepth)
                setDepthStencilState(pass, device.depthWrite);
            region(0, 0, target.width(), target.height(), true);
            transferFloats.set(JAVA_FLOAT, 0, red);
            transferFloats.set(JAVA_FLOAT, 4, green);
            transferFloats.set(JAVA_FLOAT, 8, blue);
            transferFloats.set(JAVA_FLOAT, 12, alpha);
            setVertexBytes(pass, transferFloats, 16L, 0L);
            setFragmentBytes(pass, transferFloats, 16L, 0L);
            drawTriangles(pass, 3L, 0L, 3L);
            endPass();
        }
    }

    @Override
    public void bindPipeline(HALPipelineState pipeline, Blend blend, boolean depthTest,
            Cull cull, boolean wireframe) {
        var program = (MetalPipeline) pipeline;
        program.check(device);
        this.pipeline = program;
        this.blend = blend;
        this.depth = depthTest;
        this.cull = cull;
        this.wireframe = wireframe;
    }

    @Override
    public void bindTexture(int unit, HALTexture texture, boolean linear, boolean repeat) {
        device.resources.checkOpen();
        images[unit] = (MetalTexture) texture;
        samplers[unit] = (linear ? 1 : 0) | (repeat ? 2 : 0);
    }

    @Override
    public void bindUniform(int slot, HALBuffer buffer) {
        device.resources.checkOpen();
        uniforms[slot] = (MetalBuffer) buffer;
    }

    @Override
    public void drawIndexed(HALBuffer vertices, HALBuffer indices, int offset,
            int count, boolean index32) {
        target.check(device);
        if (count == 0 || width == 0 || height == 0 || clipped && (sw == 0 || sh == 0))
            return;
        var vbo = ((MetalBuffer) vertices).handle(device, VERTEX);
        var index = (MetalBuffer) indices;
        var ibo = index.handle(device, INDEX);
        Objects.checkFromIndexSize(offset, Math.multiplyExact(count, index32 ? 4 : 2), index.length);
        if ((offset & (index32 ? 3 : 1)) != 0)
            throw new IllegalArgumentException("Misaligned index offset");
        try (var ignored = pool()) {
            var state = pipeline.state(target.pixelFormat, target.samples(), depth, blend);
            if (pass.address() == 0 || depth != passDepth)
                beginPass(target.image, target.multisample, depth ? target.depth() : NULL, NULL, false);
            if (boundState.address() != state.address()) {
                setRenderPipelineState(pass, state);
                boundState = state;
            }
            region(left, top, width, height, clipped);
            if (depth && boundDepthState.address() != device.depthTest.address()) {
                setDepthStencilState(pass, device.depthTest);
                boundDepthState = device.depthTest;
            }
            if (boundWinding != 1) {
                setFrontFacingWinding(pass, 1);
                boundWinding = 1;
            }
            long cullMode = switch (cull) {
                case NONE -> 0;
                case FRONT -> 1;
                case BACK -> 2;
            };
            if (boundCull != cullMode) {
                setCullMode(pass, cullMode);
                boundCull = cullMode;
            }
            long fillMode = wireframe ? 1 : 0;
            if (boundFill != fillMode) {
                setTriangleFillMode(pass, fillMode);
                boundFill = fillMode;
            }
            var vertexUniform = uniforms[0];
            if (vertexUniform.isInline())
                setVertexBytes(pass, vertexUniform.inlineVertexBytes(device), vertexUniform.length, 0L);
            else
                setVertexBuffer(pass, vertexUniform.vertexUniforms(device), 0L, 0L);
            if (boundVbo.address() != vbo.address()) {
                setVertexBuffer(pass, vbo, 0L, 1L);
                boundVbo = vbo;
            }
            if (pipeline.usesUniforms) {
                var fragmentUniform = uniforms[1];
                if (fragmentUniform.isInline())
                    setFragmentBytes(pass, fragmentUniform.inlineBytes(device), fragmentUniform.length, 2L);
                else
                    setFragmentBuffer(pass, fragmentUniform.handle(device, UNIFORM), 0L, 2L);
            }
            for (int unit = 0; unit < images.length; unit++) {
                if ((pipeline.textureMask & (1 << unit)) == 0)
                    continue;
                var image = images[unit];
                if (image != null)
                    image.check(device);
                var texture = image == null ? NULL : image.image;
                if (boundTex[unit].address() != texture.address()) {
                    setFragmentTexture(pass, texture, unit);
                    boundTex[unit] = texture;
                }
                var sampler = device.samplers[samplers[unit]];
                if (boundSampler[unit].address() != sampler.address()) {
                    setFragmentSamplerState(pass, sampler, unit);
                    boundSampler[unit] = sampler;
                }
            }
            MetalCalls.drawIndexed(pass, 3L, count, index32 ? 1L : 0L, ibo, offset);
        }
    }

    @Override
    public void readback(HALTexture source, int x, int y, int width, int height,
            ByteBuffer data, int stride) {
        var src = (MetalTexture) source;
        src.check(device);
        src.read(x, y, width, height, data, stride);
    }

    @Override
    public void blit(HALTexture source, HALTexture destination, int sx0, int sy0, int sx1, int sy1,
            int dx0, int dy0, int dx1, int dy1) {
        var dst = (MetalTexture) destination;
        dst.check(device);
        if (source == dst || !dst.renderTarget)
            throw new IllegalArgumentException("Invalid Metal blit target");
        copy((MetalTexture) source, dst.image, dst.multisample, dst.pixelFormat, dst.samples(), dst.width(),
                dst.height(),
                sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1);
    }

    private void copy(MetalTexture src, MemorySegment image, MemorySegment msaa, long format, int samples,
            int w, int h, int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1) {
        src.check(device);
        int x = Math.min(dx0, dx1), y = Math.min(dy0, dy1);
        int rw = Math.abs(Math.subtractExact(dx1, dx0)), rh = Math.abs(Math.subtractExact(dy1, dy0));
        if (rw == 0 || rh == 0)
            return;
        Objects.checkFromIndexSize(x, rw, w);
        Objects.checkFromIndexSize(y, rh, h);
        if (copy == null)
            copy = device.resources.track(new MetalPipeline(device, "$vertex", "$transferCopy", Layout.QUAD));
        try (var ignored = pool()) {
            var state = copy.state(format, samples, false, Blend.SRC);
            beginPass(image, msaa, NULL, NULL, false);
            setRenderPipelineState(pass, state);
            region(x, y, rw, rh, false);
            float u = (float) (dx0 < dx1 ? sx0 : sx1) / src.width();
            float v = (float) (dy0 < dy1 ? sy0 : sy1) / src.height();
            float du = (float) (dx0 < dx1 ? sx1 : sx0) / src.width() - u;
            float dv = (float) (dy0 < dy1 ? sy1 : sy0) / src.height() - v;
            transferFloats.set(JAVA_FLOAT, 0, u);
            transferFloats.set(JAVA_FLOAT, 4, v);
            transferFloats.set(JAVA_FLOAT, 8, du);
            transferFloats.set(JAVA_FLOAT, 12, dv);
            setVertexBytes(pass, transferFloats, 16L, 0L);
            setFragmentTexture(pass, src.image, 0L);
            setFragmentSamplerState(pass, device.samplers[0], 0L);
            drawTriangles(pass, 3L, 0L, 3L);
            endPass();
        }
    }

    void present(MetalTexture source, MemorySegment drawable) {
        if (drawable.address() != 0) {
            var texture = ptr(drawable, "texture");
            int w = Math.toIntExact(number(texture, "width"));
            int h = Math.toIntExact(number(texture, "height"));
            copy(source, texture, NULL, 80, 1, w, h, 0, 0, source.width(), source.height(), 0, 0, w, h);
            send(commands(), "presentDrawable:", drawable);
        }
        submit(false);
    }

    private void submit(boolean wait) {
        endPass();
        var pending = commands();
        commands = NULL;
        try {
            send(pending, "commit");
            if (wait) {
                send(pending, "waitUntilCompleted");
                if (number(pending, "status") == 5) {
                    throw new IllegalStateException(text(ptr(ptr(pending, "error"), "localizedDescription")));
                }
            }
        } finally {
            release(pending);
        }
    }

    @Override
    public void sync() {
        try (var ignored = pool()) {
            submit(true);
        }
    }
}
