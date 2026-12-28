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

package org.glavo.purefx.internal.prism.hal.d3d11;

import org.glavo.purefx.internal.prism.hal.*;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.PureGPUPipelineState.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.COM.*;

/// One immediate D3D context. Bindings are applied at draw time so clears and transfers preserve pass state.
final class Encoder implements PureGPUCommandEncoder {
    private final D3D11Device device;
    private final MemorySegment context;
    private final MemorySegment args = Arena.ofAuto().allocate(64, 8);
    private final MemorySegment nullViews = Arena.ofAuto().allocate(32, 8);
    private final D3D11Texture[] images = new D3D11Texture[4];
    private final int[] samplers = new int[4];
    private final D3D11Buffer[] constants = new D3D11Buffer[2];

    private D3D11Texture target;
    private D3D11Program pipeline;
    private Blend blend;
    private int depth, raster;
    private int vx, vy, vw, vh, left, top, right, bottom;
    private Transfer transfer;

    Encoder(D3D11Device device) {
        this.device = device;
        context = device.context();
    }

    private D3D11Texture texture(PureGPUTexture texture) {
        var image = (D3D11Texture) texture;
        image.require(device);
        return image;
    }

    void forget(D3D11Texture texture) {
        if (target == texture)
            target = null;
        for (int i = 0; i < images.length; i++)
            if (images[i] == texture)
                images[i] = null;
    }

    private void requireTarget() {
        device.resources.checkOpen();
        if (target == null)
            throw new IllegalStateException("Missing render pass");
    }

    @Override
    public void beginRenderPass(PureGPUTexture next, boolean depth) {
        var image = texture(next);
        image.renderView();
        if (depth)
            image.depthView();
        target = image;
        viewport(0, 0, target.width(), target.height());
        disableScissor();
    }

    @Override
    public void endRenderPass() {
        device.resources.checkOpen();
        target = null;
        OMSetRenderTargets.run(context, 0, NULL, NULL);
    }

    @Override
    public void viewport(int x, int y, int width, int height) {
        requireTarget();
        vx = x;
        vy = y;
        vw = width;
        vh = height;
    }

    @Override
    public void scissor(int x, int y, int width, int height) {
        requireTarget();
        left = Math.clamp(x, 0, target.width());
        top = Math.clamp(y, 0, target.height());
        right = Math.clamp((long) x + width, left, target.width());
        bottom = Math.clamp((long) y + height, top, target.height());
    }

    @Override
    public void disableScissor() {
        requireTarget();
        left = top = 0;
        right = target.width();
        bottom = target.height();
    }

    @Override
    public void clear(float red, float green, float blue, float alpha, boolean clearDepth) {
        requireTarget();
        if (left == right || top == bottom)
            return;
        if (left == 0 && top == 0 && right == target.width() && bottom == target.height()) {
            args.set(JAVA_FLOAT, 0, red);
            args.set(JAVA_FLOAT, 4, green);
            args.set(JAVA_FLOAT, 8, blue);
            args.set(JAVA_FLOAT, 12, alpha);
            ClearRenderTargetView.run(context, target.renderView(), args);
            if (clearDepth)
                ClearDepthStencilView.run(context, target.depthView(), 3, 1.0f, (byte) 0);
        } else {
            // ClearRenderTargetView ignores scissor. Use a solid quad for partial damage and padded targets.
            int color = Math.round(red * 255) | Math.round(green * 255) << 8
                    | Math.round(blue * 255) << 16 | Math.round(alpha * 255) << 24;
            transfer().draw(target, null, color, clearDepth, 0, 0, 0, 0, left, top, right, bottom);
        }
        target.dirty = true;
    }

    @Override
    public void bindPipeline(PureGPUPipelineState state, Blend blend, boolean depthTest,
            Cull cull, boolean wireframe) {
        var shader = (D3D11Program) state;
        shader.require(device);
        this.pipeline = shader;
        this.blend = blend;
        this.depth = depthTest ? 1 : 0;
        raster = cull.ordinal() + (wireframe ? 3 : 0);
    }

    @Override
    public void bindTexture(int unit, PureGPUTexture image, boolean linear, boolean repeat) {
        device.resources.checkOpen();
        images[unit] = image == null ? null : texture(image);
        samplers[unit] = (linear ? 1 : 0) | (repeat ? 2 : 0);
    }

    @Override
    public void bindUniform(int slot, PureGPUBuffer buffer) {
        var data = (D3D11Buffer) buffer;
        data.ptr(device, PureGPUBuffer.Kind.UNIFORM);
        constants[slot] = data;
    }

    private void bind(MemorySegment output, MemorySegment zBuffer, D3D11Program program,
            Blend mode, int depth, int raster, int x, int y, int w, int h,
            int left, int top, int right, int bottom) {
        args.set(ADDRESS, 0, output);
        OMSetRenderTargets.run(context, 1, args, zBuffer);
        args.set(JAVA_FLOAT, 0, x);
        args.set(JAVA_FLOAT, 4, y);
        args.set(JAVA_FLOAT, 8, w);
        args.set(JAVA_FLOAT, 12, h);
        args.set(JAVA_FLOAT, 16, 0);
        args.set(JAVA_FLOAT, 20, 1);
        RSSetViewports.run(context, 1, args);
        args.set(JAVA_INT, 0, left);
        args.set(JAVA_INT, 4, top);
        args.set(JAVA_INT, 8, right);
        args.set(JAVA_INT, 12, bottom);
        RSSetScissorRects.run(context, 1, args);
        RSSetState.run(context, device.rasters[raster]);
        OMSetBlendState.run(context, device.blends[mode.ordinal()], NULL, -1);
        OMSetDepthStencilState.run(context, device.depths[depth], 0);
        VSSetShader.run(context, program.vertex.code, NULL, 0);
        PSSetShader.run(context, program.pixel.ptr(), NULL, 0);
        IASetInputLayout.run(context, program.vertex.input);
        IASetPrimitiveTopology.run(context, 4); // TRIANGLELIST
    }

    private void draw(int stride, D3D11Buffer vertices, D3D11Buffer indices, int offset, int count, boolean wide) {
        args.set(ADDRESS, 0, vertices.ptr(device, PureGPUBuffer.Kind.VERTEX));
        args.set(JAVA_INT, 8, stride);
        args.set(JAVA_INT, 12, 0);
        IASetVertexBuffers.run(context, 0, 1, args, args.asSlice(8), args.asSlice(12));
        IASetIndexBuffer.run(context, indices.ptr(device, PureGPUBuffer.Kind.INDEX), wide ? 42 : 57, offset);
        DrawIndexed.run(context, count, 0, 0);
        PSSetShaderResources.run(context, 0, 4, nullViews);
        OMSetRenderTargets.run(context, 0, NULL, NULL);
    }

    @Override
    public void drawIndexed(PureGPUBuffer vertices, PureGPUBuffer indices, int offset,
            int count, boolean wide) {
        requireTarget();
        if (pipeline == null)
            throw new IllegalStateException("Missing shader program");
        pipeline.require(device);
        int bytes = wide ? 4 : 2;
        Objects.checkFromIndexSize(offset, Math.multiplyExact(count, bytes), ((D3D11Buffer) indices).size);
        if (offset % bytes != 0)
            throw new IllegalArgumentException("Misaligned index offset");
        bind(target.renderView(), depth == 0 ? NULL : target.depthView(), pipeline,
                blend, depth, raster, vx, vy, vw, vh, left, top, right, bottom);
        for (int i = 0; i < constants.length; i++) {
            if (constants[i] == null)
                continue;
            args.set(ADDRESS, 0, constants[i].uniform(device, i));
            (i == 0 ? VSSetConstantBuffers : PSSetConstantBuffers).run(context, i, 1, args);
        }
        for (int i = 0; i < images.length; i++) {
            var image = images[i];
            args.setAtIndex(ADDRESS, i, image == null || image == target ? NULL : image.sampled());
            args.setAtIndex(ADDRESS, 4 + i, device.samplers[samplers[i]]);
        }
        PSSetShaderResources.run(context, 0, 4, args);
        PSSetSamplers.run(context, 0, 4, args.asSlice(4 * ADDRESS.byteSize()));
        draw(pipeline.vertex.stride, (D3D11Buffer) vertices, (D3D11Buffer) indices, offset, count, wide);
        target.dirty = true;
    }

    @Override
    public void blit(PureGPUTexture source, PureGPUTexture destination,
            int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1) {
        var src = texture(source);
        var dst = texture(destination);
        if (src == dst)
            throw new IllegalArgumentException("Overlapping D3D blit");
        transfer().draw(dst, src, -1, false, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1);
        dst.dirty = true;
    }

    void present(D3D11Texture source, MemorySegment output, MemorySegment view, int width, int height) {
        source.require(device);
        if (source.format() == PureGPUTexture.Format.BGRA8 && source.width() == width && source.height() == height) {
            CopyResource.run(context, output, source.readImage());
        } else {
            transfer().draw(view, NULL, width, height, source, -1, false,
                    0, 0, source.width(), source.height(), 0, 0, width, height);
        }
    }

    @Override
    public void readback(PureGPUTexture source, int x, int y, int w, int h, ByteBuffer data, int stride) {
        texture(source).read(x, y, w, h, data, stride);
    }

    @Override
    public void sync() {
        device.resources.checkOpen();
        try (var arena = Arena.ofConfined();
                var query = create(CreateQuery, device.ptr(), ints(arena, 0, 0))) {
            End.run(context, query.ptr());
            Flush.run(context);
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (GetData.checked(GetData.result(context, query.ptr(), NULL, 0, 0)) == 1) {
                if (System.nanoTime() > deadline)
                    throw new IllegalStateException("D3D11 query timeout");
                LockSupport.parkNanos(100_000);
            }
        }
    }

    private Transfer transfer() {
        if (transfer == null)
            transfer = new Transfer();
        return transfer;
    }

    /// Internal clear and stretch blits reuse the catalog's standard Prism programs.
    private final class Transfer {
        private final D3D11Program fill = program("Solid_Color"), copy = program("Solid_TextureRGB");
        private final D3D11Buffer vertices = (D3D11Buffer) device.createBuffer(PureGPUBuffer.Kind.VERTEX, 128);
        private final D3D11Buffer indices = (D3D11Buffer) device.createBuffer(PureGPUBuffer.Kind.INDEX, 12);
        private final D3D11Buffer matrix = (D3D11Buffer) device.createBuffer(PureGPUBuffer.Kind.UNIFORM, 64);
        private final ByteBuffer data = ByteBuffer.allocateDirect(128).order(ByteOrder.nativeOrder());

        Transfer() {
            for (int i = 0; i < 4; i++)
                data.putFloat(i * 20, 1);
            matrix.upload(data.limit(64));
            data.clear().asShortBuffer().put(new short[] { 0, 1, 2, 2, 1, 3 });
            indices.upload(data.limit(12));
        }

        private D3D11Program program(String name) {
            return (D3D11Program) device.createPipeline("PrismVertex", name, Layout.QUAD);
        }

        void draw(D3D11Texture dst, D3D11Texture src, int color, boolean clearDepth,
                int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1) {
            draw(dst.renderView(), clearDepth ? dst.depthView() : NULL, dst.width(), dst.height(),
                    src, color, clearDepth, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1);
        }

        void draw(MemorySegment view, MemorySegment zView, int width, int height,
                D3D11Texture src, int color, boolean clearDepth,
                int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1) {
            data.clear();
            for (int i = 0; i < 4; i++) {
                boolean first = (i & 1) == 0, top = (i & 2) == 0;
                data.putFloat(2f * (first ? dx0 : dx1) / width - 1);
                data.putFloat(2f * (top ? dy0 : dy1) / height - 1);
                data.putFloat(1).putInt(color);
                data.putFloat(src == null ? 0 : (float) (first ? sx0 : sx1) / src.width());
                data.putFloat(src == null ? 0 : (float) (top ? sy0 : sy1) / src.height());
                data.putLong(0);
            }
            vertices.upload(data.flip());
            bind(view, zView, src == null ? fill : copy, Blend.SRC, clearDepth ? 2 : 0,
                    0, 0, 0, width, height, 0, 0, width, height);
            args.set(ADDRESS, 0, matrix.uniform(device, 0));
            VSSetConstantBuffers.run(context, 0, 1, args);
            if (src != null) {
                args.set(ADDRESS, 0, src.sampled());
                PSSetShaderResources.run(context, 0, 1, args);
                args.set(ADDRESS, 0, device.samplers[0]);
                PSSetSamplers.run(context, 0, 1, args);
            }
            Encoder.this.draw(32, vertices, indices, 0, 6, false);
        }
    }
}
