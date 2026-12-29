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
import static org.glavo.purefx.internal.prism.hal.HALPipelineState.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.COM.*;

/// One immediate D3D context. Bindings are applied at draw time so clears and transfers preserve pass state.
final class Encoder implements HALCommandEncoder, AutoCloseable {
    private final D3D11Device device;
    private final MemorySegment context;
    private final MemorySegment args = Arena.ofAuto().allocate(64, 8);
    private final MemorySegment argsOffset8 = args.asSlice(8, 4);
    private final MemorySegment argsOffset12 = args.asSlice(12, 4);
    private final MemorySegment argsSamplers = args.asSlice(4 * ADDRESS.byteSize(), 4 * ADDRESS.byteSize());
    private final MemorySegment nullViews = Arena.ofAuto().allocate(32, 8);
    private final D3D11Texture[] images = new D3D11Texture[4];
    private final int[] samplers = new int[4];
    private final D3D11Buffer[] constants = new D3D11Buffer[2];

    private final MemorySegment[] boundCB = { NULL, NULL };
    private final D3D11Texture[] boundSrvTex = new D3D11Texture[4];
    private final MemorySegment[] boundSrv = { NULL, NULL, NULL, NULL };
    private final int[] boundSampler = { -1, -1, -1, -1 };
    private D3D11Texture boundRtvTex;
    private MemorySegment boundRtv = NULL;
    private MemorySegment boundDsv = NULL;
    private int boundVx = -1, boundVy, boundVw, boundVh;
    private int boundLeft = -1, boundTop, boundRight, boundBottom;
    private int boundRaster = -1, boundBlend = -1, boundDepth = -1;
    private D3D11Program boundProgram;
    private boolean boundTopology;
    private MemorySegment boundVb = NULL;
    private int boundVbStride, boundVbOffset;
    private MemorySegment boundIb = NULL;
    private int boundIbFormat, boundIbOffset;

    private D3D11Texture target;
    private D3D11Program pipeline;
    private Blend blend;
    private int depth, raster;
    private int vx, vy, vw, vh, left, top, right, bottom;
    private Transfer transfer;
    private COM syncQuery;

    Encoder(D3D11Device device) {
        this.device = device;
        context = device.context();
    }

    private D3D11Texture texture(HALTexture texture) {
        var image = (D3D11Texture) texture;
        image.require(device);
        return image;
    }

    private void unbindShaderResources() {
        PSSetShaderResources.run(context, 0, 4, nullViews);
        for (int i = 0; i < boundSrv.length; i++) {
            boundSrv[i] = NULL;
            boundSrvTex[i] = null;
        }
    }

    private void unbindTargetsAndResources() {
        unbindShaderResources();
        if (boundRtv.address() != 0 || boundDsv.address() != 0) {
            OMSetRenderTargets.run(context, 0, NULL, NULL);
            boundRtv = NULL;
            boundDsv = NULL;
            boundRtvTex = null;
        }
    }

    private void unbindIfSampled(D3D11Texture image) {
        for (int i = 0; i < boundSrvTex.length; i++) {
            if (boundSrvTex[i] == image) {
                unbindShaderResources();
                return;
            }
        }
    }

    void forget(D3D11Texture texture) {
        boolean affected = false;
        if (target == texture) {
            target = null;
            affected = true;
        }
        if (boundRtvTex == texture)
            affected = true;
        for (int i = 0; i < images.length; i++)
            if (images[i] == texture)
                images[i] = null;
        for (int i = 0; i < boundSrvTex.length; i++) {
            if (boundSrvTex[i] == texture) {
                affected = true;
                break;
            }
        }
        if (affected)
            unbindTargetsAndResources();
    }

    private void requireTarget() {
        device.resources.checkOpen();
        if (target == null)
            throw new IllegalStateException("Missing render pass");
    }

    @Override
    public void beginRenderPass(HALTexture next, boolean depth) {
        var image = texture(next);
        image.renderView();
        if (depth)
            image.depthView();
        if (boundRtvTex != image)
            unbindIfSampled(image);
        target = image;
        viewport(0, 0, target.width(), target.height());
        disableScissor();
    }

    @Override
    public void endRenderPass() {
        device.resources.checkOpen();
        target = null;
        unbindTargetsAndResources();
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
            unbindIfSampled(target);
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
    public void bindPipeline(HALPipelineState state, Blend blend, boolean depthTest,
            Cull cull, boolean wireframe) {
        var shader = (D3D11Program) state;
        shader.require(device);
        this.pipeline = shader;
        this.blend = blend;
        this.depth = depthTest ? 1 : 0;
        raster = cull.ordinal() + (wireframe ? 3 : 0);
    }

    @Override
    public void bindTexture(int unit, HALTexture image, boolean linear, boolean repeat) {
        device.resources.checkOpen();
        images[unit] = image == null ? null : texture(image);
        samplers[unit] = (linear ? 1 : 0) | (repeat ? 2 : 0);
    }

    @Override
    public void bindUniform(int slot, HALBuffer buffer) {
        var data = (D3D11Buffer) buffer;
        data.ptr(device, HALBuffer.Kind.UNIFORM);
        constants[slot] = data;
    }

    private void bind(D3D11Texture outputTex, MemorySegment output, MemorySegment zBuffer, D3D11Program program,
            Blend mode, int depth, int raster, int x, int y, int w, int h,
            int left, int top, int right, int bottom) {
        if (output.address() != boundRtv.address() || zBuffer.address() != boundDsv.address()) {
            if (outputTex != null)
                unbindIfSampled(outputTex);
            else
                unbindShaderResources();
            args.set(ADDRESS, 0, output);
            OMSetRenderTargets.run(context, 1, args, zBuffer);
            boundRtvTex = outputTex;
            boundRtv = output;
            boundDsv = zBuffer;
        }
        if (x != boundVx || y != boundVy || w != boundVw || h != boundVh) {
            args.set(JAVA_FLOAT, 0, x);
            args.set(JAVA_FLOAT, 4, y);
            args.set(JAVA_FLOAT, 8, w);
            args.set(JAVA_FLOAT, 12, h);
            args.set(JAVA_FLOAT, 16, 0);
            args.set(JAVA_FLOAT, 20, 1);
            RSSetViewports.run(context, 1, args);
            boundVx = x;
            boundVy = y;
            boundVw = w;
            boundVh = h;
        }
        if (left != boundLeft || top != boundTop || right != boundRight || bottom != boundBottom) {
            args.set(JAVA_INT, 0, left);
            args.set(JAVA_INT, 4, top);
            args.set(JAVA_INT, 8, right);
            args.set(JAVA_INT, 12, bottom);
            RSSetScissorRects.run(context, 1, args);
            boundLeft = left;
            boundTop = top;
            boundRight = right;
            boundBottom = bottom;
        }
        if (raster != boundRaster) {
            RSSetState.run(context, device.rasters[raster]);
            boundRaster = raster;
        }
        int blendOrdinal = mode.ordinal();
        if (blendOrdinal != boundBlend) {
            OMSetBlendState.run(context, device.blends[blendOrdinal], NULL, -1);
            boundBlend = blendOrdinal;
        }
        if (depth != boundDepth) {
            OMSetDepthStencilState.run(context, device.depths[depth], 0);
            boundDepth = depth;
        }
        if (program != boundProgram) {
            if (boundProgram == null || program.vertex != boundProgram.vertex) {
                VSSetShader.run(context, program.vertex.code, NULL, 0);
                IASetInputLayout.run(context, program.vertex.input);
            }
            PSSetShader.run(context, program.pixel.ptr(), NULL, 0);
            boundProgram = program;
        }
        if (!boundTopology) {
            IASetPrimitiveTopology.run(context, 4); // TRIANGLELIST
            boundTopology = true;
        }
    }

    private void draw(int stride, D3D11Buffer vertices, int vertexOffset,
            D3D11Buffer indices, int offset, int count, boolean wide) {
        var vb = vertices.ptr(device, HALBuffer.Kind.VERTEX);
        if (vb.address() != boundVb.address() || stride != boundVbStride || vertexOffset != boundVbOffset) {
            args.set(ADDRESS, 0, vb);
            args.set(JAVA_INT, 8, stride);
            args.set(JAVA_INT, 12, vertexOffset);
            IASetVertexBuffers.run(context, 0, 1, args, argsOffset8, argsOffset12);
            boundVb = vb;
            boundVbStride = stride;
            boundVbOffset = vertexOffset;
        }
        var ib = indices.ptr(device, HALBuffer.Kind.INDEX);
        int format = wide ? 42 : 57;
        if (ib.address() != boundIb.address() || format != boundIbFormat || offset != boundIbOffset) {
            IASetIndexBuffer.run(context, ib, format, offset);
            boundIb = ib;
            boundIbFormat = format;
            boundIbOffset = offset;
        }
        DrawIndexed.run(context, count, 0, 0);
    }

    @Override
    public void drawIndexed(HALBuffer vertices, HALBuffer indices, int offset,
            int count, boolean wide) {
        drawIndexed(vertices, 0, indices, offset, count, wide);
    }

    @Override
    public void drawIndexed(HALBuffer vertices, int vertexOffset, HALBuffer indices,
            int offset, int count, boolean wide) {
        requireTarget();
        if (pipeline == null)
            throw new IllegalStateException("Missing shader program");
        pipeline.require(device);
        int bytes = wide ? 4 : 2;
        Objects.checkFromIndexSize(offset, Math.multiplyExact(count, bytes), ((D3D11Buffer) indices).size);
        if (offset % bytes != 0)
            throw new IllegalArgumentException("Misaligned index offset");
        bind(target, target.renderView(), depth == 0 ? NULL : target.depthView(), pipeline,
                blend, depth, raster, vx, vy, vw, vh, left, top, right, bottom);
        for (int i = 0; i < constants.length; i++) {
            if (constants[i] == null)
                continue;
            var cb = constants[i].uniform(device, i);
            if (cb.address() != boundCB[i].address()) {
                args.set(ADDRESS, 0, cb);
                (i == 0 ? VSSetConstantBuffers : PSSetConstantBuffers).run(context, i, 1, args);
                boundCB[i] = cb;
            }
        }
        boolean srvDirty = false;
        boolean samplerDirty = false;
        for (int i = 0; i < images.length; i++) {
            var image = images[i];
            var srvTex = image == null || image == target ? null : image;
            var srv = srvTex == null ? NULL : srvTex.sampled();
            args.setAtIndex(ADDRESS, i, srv);
            if (srv.address() != boundSrv[i].address() || srvTex != boundSrvTex[i]) {
                boundSrv[i] = srv;
                boundSrvTex[i] = srvTex;
                srvDirty = true;
            }
            int sampler = samplers[i];
            args.setAtIndex(ADDRESS, 4 + i, device.samplers[sampler]);
            if (sampler != boundSampler[i]) {
                boundSampler[i] = sampler;
                samplerDirty = true;
            }
        }
        if (srvDirty)
            PSSetShaderResources.run(context, 0, 4, args);
        if (samplerDirty)
            PSSetSamplers.run(context, 0, 4, argsSamplers);
        draw(pipeline.vertex.stride, (D3D11Buffer) vertices, vertexOffset,
                (D3D11Buffer) indices, offset, count, wide);
        target.dirty = true;
    }

    @Override
    public void blit(HALTexture source, HALTexture destination,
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
        unbindTargetsAndResources();
        if (source.format() == HALTexture.Format.BGRA8 && source.width() == width && source.height() == height) {
            CopyResource.run(context, output, source.readImage());
        } else {
            transfer().draw(null, view, NULL, width, height, source, -1, false,
                    0, 0, source.width(), source.height(), 0, 0, width, height);
        }
    }

    @Override
    public void readback(HALTexture source, int x, int y, int w, int h, ByteBuffer data, int stride) {
        var image = texture(source);
        if (boundRtvTex == image)
            unbindTargetsAndResources();
        image.read(x, y, w, h, data, stride);
    }

    @Override
    public void sync() {
        device.resources.checkOpen();
        if (syncQuery == null) {
            try (var arena = Arena.ofConfined()) {
                syncQuery = create(CreateQuery, device.ptr(), ints(arena, 0, 0));
            }
        }
        End.run(context, syncQuery.ptr());
        Flush.run(context);
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (GetData.checked(GetData.result(context, syncQuery.ptr(), NULL, 0, 0)) == 1) {
            if (System.nanoTime() > deadline)
                throw new IllegalStateException("D3D11 query timeout");
            LockSupport.parkNanos(100_000);
        }
    }

    @Override
    public void close() {
        if (syncQuery != null) {
            syncQuery.close();
            syncQuery = null;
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
        private final D3D11Buffer vertices = (D3D11Buffer) device.createBuffer(HALBuffer.Kind.VERTEX, 128);
        private final D3D11Buffer indices = (D3D11Buffer) device.createBuffer(HALBuffer.Kind.INDEX, 12);
        private final D3D11Buffer matrix = (D3D11Buffer) device.createBuffer(HALBuffer.Kind.UNIFORM, 64);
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
            draw(dst, dst.renderView(), clearDepth ? dst.depthView() : NULL, dst.width(), dst.height(),
                    src, color, clearDepth, sx0, sy0, sx1, sy1, dx0, dy0, dx1, dy1);
        }

        void draw(D3D11Texture dst, MemorySegment view, MemorySegment zView, int width, int height,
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
            bind(dst, view, zView, src == null ? fill : copy, Blend.SRC, clearDepth ? 2 : 0,
                    0, 0, 0, width, height, 0, 0, width, height);
            var cb = matrix.uniform(device, 0);
            if (cb.address() != boundCB[0].address()) {
                args.set(ADDRESS, 0, cb);
                VSSetConstantBuffers.run(context, 0, 1, args);
                boundCB[0] = cb;
            }
            if (src != null) {
                var srv = src.sampled();
                if (srv.address() != boundSrv[0].address() || boundSrvTex[0] != src) {
                    args.set(ADDRESS, 0, srv);
                    PSSetShaderResources.run(context, 0, 1, args);
                    boundSrv[0] = srv;
                    boundSrvTex[0] = src;
                }
                if (boundSampler[0] != 0) {
                    args.set(ADDRESS, 0, device.samplers[0]);
                    PSSetSamplers.run(context, 0, 1, args);
                    boundSampler[0] = 0;
                }
            }
            Encoder.this.draw(32, vertices, 0, indices, 0, 6, false);
            unbindTargetsAndResources();
        }
    }
}
