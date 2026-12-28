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

package org.glavo.purefx.internal.prism.hal.webgl2;

import org.glavo.purefx.internal.prism.hal.*;
import org.glavo.purefx.internal.prism.hal.HALPipelineState.Blend;
import org.glavo.purefx.internal.prism.hal.HALPipelineState.Cull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

import static java.lang.Float.floatToRawIntBits;
import static org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Batch.*;

final class WebGL2Encoder implements HALCommandEncoder {
    private final WebGL2Device device;
    private WebGL2Texture target;
    private boolean depth;
    private int[] viewport;
    private int[] scissor;
    private WebGL2PipelineState pipeline;
    private int[] pipelineState;
    private final WebGL2Buffer[] uniforms = new WebGL2Buffer[2];
    private final WebGL2Texture[] textures = new WebGL2Texture[15];
    private final int[] sampling = new int[textures.length];
    private int request;

    WebGL2Encoder(WebGL2Device device) {
        this.device = device;
    }

    // Prism may reuse a pass and bindings across multiple presents.
    void restore(WebGL2Batch out) {
        restore(out, false);
    }

    private void restore(WebGL2Batch out, boolean draw) {
        restoreTarget(out);
        if (pipeline != null)
            out.command(PIPELINE, pipelineState);
        for (int i = 0; i < uniforms.length; i++)
            if (uniforms[i] != null)
                out.command(UNIFORM, i, uniforms[i].id);
        for (int i = 0; i < textures.length; i++)
            if (draw ? pipeline.samples(i) : textures[i] != null)
                out.command(TEXTURE_UNIT, i, textures[i] == null ? 0 : textures[i].id, sampling[i]);
    }

    private void restoreTarget(WebGL2Batch out) {
        if (target != null) {
            out.command(BEGIN, target.id, depth ? 1 : 0);
            if (viewport != null)
                out.command(VIEWPORT, viewport);
            if (scissor != null)
                out.command(SCISSOR, scissor);
        }
    }

    void forget(WebGL2Resource resource) {
        if (target == resource)
            target = null;
        if (pipeline == resource)
            pipeline = null;
        for (int i = 0; i < uniforms.length; i++)
            if (uniforms[i] == resource)
                uniforms[i] = null;
        for (int i = 0; i < textures.length; i++)
            if (textures[i] == resource)
                textures[i] = null;
    }

    private void requirePass() {
        if (target == null)
            throw new IllegalStateException("Missing WebGL 2 render pass");
    }

    @Override
    public void beginRenderPass(HALTexture texture, boolean depth) {
        var next = (WebGL2Texture) texture;
        device.command(BEGIN, next.id(device), depth ? 1 : 0);
        target = next;
        this.depth = depth;
        viewport = scissor = null;
    }

    @Override
    public void endRenderPass() {
        device.command(END);
        target = null;
    }

    @Override
    public void viewport(int x, int y, int width, int height) {
        requirePass();
        viewport = new int[] { x, y, width, height };
        device.command(VIEWPORT, viewport);
    }

    @Override
    public void scissor(int x, int y, int width, int height) {
        scissor = new int[] { x, y, Math.max(0, width), Math.max(0, height) };
        device.command(SCISSOR, scissor);
    }

    @Override
    public void disableScissor() {
        scissor = null;
        device.command(DISABLE_SCISSOR);
    }

    @Override
    public void clear(float red, float green, float blue, float alpha, boolean depth) {
        requirePass();
        int[] args = { floatToRawIntBits(red), floatToRawIntBits(green), floatToRawIntBits(blue),
                floatToRawIntBits(alpha), depth ? 1 : 0 };
        device.command(CLEAR, args);
        if (!target.presented) {
            if (scissor == null || java.util.Arrays.equals(scissor, viewport))
                device.history.clear(target.id);
            var copy = new WebGL2Batch();
            restoreTarget(copy);
            copy.command(CLEAR, args);
            copy.command(END);
            device.history.remember(target.id, copy);
        }
    }

    @Override
    public void bindPipeline(HALPipelineState state, Blend blend, boolean depth, Cull cull, boolean wireframe) {
        var next = (WebGL2PipelineState) state;
        int[] args = { next.id(device), blend.ordinal(), depth ? 1 : 0, cull.ordinal(), wireframe ? 1 : 0 };
        device.command(PIPELINE, args);
        pipeline = next;
        pipelineState = args;
    }

    @Override
    public void bindTexture(int unit, HALTexture texture, boolean linear, boolean repeat) {
        Objects.checkIndex(unit, textures.length);
        var image = (WebGL2Texture) texture;
        int flags = (linear ? 1 : 0) | (repeat ? 2 : 0);
        device.command(TEXTURE_UNIT, unit, image == null ? 0 : image.id(device), flags);
        textures[unit] = image;
        sampling[unit] = flags;
    }

    private int buffer(HALBuffer buffer, HALBuffer.Kind kind) {
        if (buffer.kind() != kind)
            throw new IllegalArgumentException("Expected " + kind + " buffer");
        return ((WebGL2Buffer) buffer).id(device);
    }

    @Override
    public void bindUniform(int slot, HALBuffer buffer) {
        Objects.checkIndex(slot, uniforms.length);
        device.command(UNIFORM, slot, buffer == null ? 0 : buffer(buffer, HALBuffer.Kind.UNIFORM));
        uniforms[slot] = (WebGL2Buffer) buffer;
    }

    @Override
    public void drawIndexed(HALBuffer vertices, HALBuffer indices, int offset, int count, boolean index32) {
        requirePass();
        if (pipeline == null)
            throw new IllegalStateException("Missing WebGL 2 pipeline");
        int size = index32 ? 4 : 2;
        Objects.checkFromIndexSize(offset, Math.multiplyExact(count, size), ((WebGL2Buffer) indices).size);
        if (offset % size != 0)
            throw new IllegalArgumentException("Misaligned index offset");
        int[] args = { buffer(vertices, HALBuffer.Kind.VERTEX), buffer(indices, HALBuffer.Kind.INDEX),
                offset, count, size };
        device.command(DRAW, args);
        if (!target.presented) {
            var copy = new WebGL2Batch();
            restore(copy, true);
            int[] dependencies = new int[3 + uniforms.length + textures.length];
            dependencies[0] = pipeline.id;
            dependencies[1] = args[0];
            dependencies[2] = args[1];
            // Quad indices are static. Vertices and uniforms change between draws.
            ((WebGL2Buffer) vertices).write(copy);
            for (int i = 0; i < uniforms.length; i++) {
                if (uniforms[i] != null) {
                    dependencies[3 + i] = uniforms[i].id;
                    uniforms[i].write(copy);
                }
            }
            for (int i = 0; i < textures.length; i++)
                if (textures[i] != null && pipeline.samples(i))
                    dependencies[3 + uniforms.length + i] = textures[i].id;
            copy.command(DRAW, args);
            copy.command(END);
            device.history.remember(target.id, copy, dependencies);
        }
    }

    @Override
    public void blit(HALTexture source, HALTexture destination, int sx0, int sy0, int sx1, int sy1,
            int dx0, int dy0, int dx1, int dy1) {
        var dest = (WebGL2Texture) destination;
        int[] args = { ((WebGL2Texture) source).id(device), dest.id(device),
                sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1 };
        device.command(BLIT, args);
        if (!dest.presented) {
            var copy = new WebGL2Batch();
            copy.command(BLIT, args);
            device.history.remember(dest.id, copy, args[0]);
        }
    }

    @Override
    public void readback(HALTexture source, int x, int y, int width, int height, ByteBuffer data, int stride) {
        var image = (WebGL2Texture) source;
        image.checkRect(x, y, width, height);
        if (width == 0 || height == 0)
            return;
        int rowSize = width * 4;
        if (stride < rowSize || data.remaining() < (long) stride * (height - 1) + rowSize || data.isReadOnly())
            throw new IllegalArgumentException("Invalid WebGL 2 readback destination");
        var pixels = device.readback(++request, image.id(device), x, y, width, height);
        var rgba = ByteBuffer.wrap(pixels).order(ByteOrder.LITTLE_ENDIAN);
        var bgra = data.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        for (int row = 0; row < height; row++)
            WebGL2Texture.swapRedBlue(rgba, row * rowSize, bgra, bgra.position() + row * stride, rowSize);
    }

    @Override
    public void sync() {
        device.batch();
        device.flush(false);
    }
}
