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

package org.glavo.purefx.internal.prism.gpu;

import com.sun.glass.ui.Screen;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.Vec3d;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.geom.transform.GeneralTransform3D;
import com.sun.javafx.sg.prism.NGCamera;
import com.sun.javafx.sg.prism.NGDefaultCamera;
import com.sun.prism.*;
import com.sun.prism.impl.ps.BaseShaderContext;
import com.sun.prism.paint.Color;
import com.sun.prism.ps.Shader;
import org.glavo.purefx.internal.prism.hal.*;
import org.glavo.purefx.internal.prism.shader.PureShaderLayout;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;

import static org.glavo.purefx.internal.prism.hal.HALBuffer.Kind.*;
import static org.glavo.purefx.internal.prism.hal.HALPipelineState.*;

final class GPUContext extends BaseShaderContext {
    private static final int QUADS = 4096;
    static final int MAX_SCRATCH_BYTES = 256 << 10;
    private final State state = new State();
    final HALDevice device;
    final HALCommandEncoder encoder;
    private final HashMap<String, HALPipelineState> pipelines = new HashMap<>();
    private final ByteBuffer staging = bytes(QUADS * 4 * 32);
    private final MemorySegment stagingSegment = MemorySegment.ofBuffer(staging);
    private final HALBuffer vertices, indices;
    private int vertexCursor;
    private final HALBuffer[] uniforms = new HALBuffer[2];
    private final GPUTexture[] textures = new GPUTexture[4];
    private final boolean[] quadLinearFiltering = new boolean[textures.length];
    private final GeneralTransform3D scratch = new GeneralTransform3D();
    final GeneralTransform3D projection = new GeneralTransform3D();
    final GeneralTransform3D world = new GeneralTransform3D();
    final Vec3d eye = new Vec3d();
    private final ByteBuffer transform = bytes(64);
    private int transformVersion = 1;
    private int uploadedTransformVersion;
    private GPUShader uploadedFragmentShader;
    private int uploadedFragmentVersion;
    private ByteBuffer scratchBuffer;
    private GPURenderTarget target;
    private Rectangle clip;
    private Blend blend = Blend.SRC_OVER;
    private boolean depth;
    GPUShader shader;

    static ByteBuffer bytes(int n) {
        return ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder());
    }

    private static int nextPowerOfTwo(int value) {
        if (value <= 1)
            return 1;
        int high = Integer.highestOneBit(value - 1);
        return high >= (1 << 30) ? value : high << 1;
    }

    /// Allocates a transient confined arena for scratch requests exceeding the resident cap.
    @Nullable Arena transientScratchArena(int size) {
        return size > MAX_SCRATCH_BYTES ? Arena.ofConfined() : null;
    }

    ByteBuffer scratchBuffer(int size, @Nullable Arena transientArena) {
        if (transientArena != null) {
            return transientArena.allocate(size, 16).asByteBuffer().order(ByteOrder.LITTLE_ENDIAN);
        }
        if (scratchBuffer == null || scratchBuffer.capacity() < size) {
            int capacity = Math.max(4096, Math.min(MAX_SCRATCH_BYTES, nextPowerOfTwo(size)));
            scratchBuffer = ByteBuffer.allocateDirect(capacity).order(ByteOrder.LITTLE_ENDIAN);
        }
        scratchBuffer.order(ByteOrder.LITTLE_ENDIAN).clear().limit(size);
        return scratchBuffer;
    }

    GPUContext(Screen screen, GPUResourceFactory factory, HALDevice device) {
        super(screen, factory, QUADS);
        this.device = device;
        encoder = device.encoder();
        int vertexCapacity = device.supportsStreamingVertexOffset()
                ? staging.capacity() * 4
                : staging.capacity();
        vertices = device.createBuffer(VERTEX, vertexCapacity);
        indices = device.createBuffer(INDEX, QUADS * 12);
        for (int v = 0; v < QUADS * 4; v += 4) {
            staging.putShort((short) v).putShort((short) (v + 1)).putShort((short) (v + 2))
                    .putShort((short) (v + 2)).putShort((short) (v + 1)).putShort((short) (v + 3));
        }
        indices.upload(staging.flip());
    }

    @Override
    protected State updateRenderTarget(RenderTarget next, NGCamera camera, boolean depthTest) {
        target = (GPURenderTarget) next;
        depth = depthTest;
        encoder.beginRenderPass(target.handle(), depth);
        int w = next.getContentWidth(), h = next.getContentHeight();
        encoder.viewport(next.getContentX(), next.getContentY(), w, h);
        updateClipRect(clip);
        if (camera instanceof NGDefaultCamera parallel)
            parallel.validate(w, h);
        camera.getProjViewTx(scratch);
        if (!(camera instanceof NGDefaultCamera))
            scratch.scale(camera.getViewWidth() / w, camera.getViewHeight() / h, 1);
        // The first row of every render texture is the top row in Prism.
        projection.setIdentity().scale(1, -1, 1).mul(scratch);
        camera.getPositionInWorld(eye);
        return state;
    }

    @Override
    protected void releaseRenderTarget() {
        target = null;
        java.util.Arrays.fill(textures, null);
        super.releaseRenderTarget();
    }

    @Override
    protected void setTexture(int unit, Texture texture) {
        // Canvas restores the texture filter before the queued quads are drawn.
        super.setTexture(unit, texture);
        if (texture != null && quadLinearFiltering[unit] != texture.getLinearFiltering()) {
            flushVertexBuffer();
            quadLinearFiltering[unit] = texture.getLinearFiltering();
        }
    }

    @Override
    protected void updateTexture(int unit, Texture texture) {
        textures[unit] = (GPUTexture) texture;
    }

    @Override
    protected void updateShaderTransform(Shader shader, BaseTransform xform) {
        scratch.set(projection);
        if (xform != null)
            scratch.mul(xform);
        scratch.mul(getPerspectiveTransformNoClone());
        matrix(transform, 0, scratch, false);
        transformVersion++;
    }

    static void matrix(ByteBuffer data, int offset, GeneralTransform3D matrix, boolean transpose) {
        for (int j = 0; j < 16; j++) {
            data.putFloat(offset + j * 4, (float) matrix.get(transpose ? (j % 4) * 4 + j / 4 : j));
        }
    }

    @Override
    protected void updateWorldTransform(BaseTransform xform) {
        world.setIdentity();
        if (xform != null)
            world.mul(xform);
    }

    @Override
    protected void updateClipRect(Rectangle rect) {
        clip = rect;
        int x = target.getContentX(), y = target.getContentY();
        if (rect != null) {
            encoder.scissor(x + rect.x, y + rect.y, rect.width, rect.height);
        } else if (x != 0 || y != 0) {
            encoder.scissor(x, y, target.getContentWidth(), target.getContentHeight());
        } else {
            encoder.disableScissor();
        }
    }

    @Override
    protected void setDeviceParametersFor2D() {
        updateClipRect(null);
    }

    @Override
    protected void setDeviceParametersFor3D() {
        updateClipRect(null);
    }

    @Override
    protected void updateCompositeMode(CompositeMode mode) {
        blend = Blend.valueOf(mode.name());
    }

    void clear(Color color, boolean clearDepth) {
        flushVertexBuffer();
        encoder.clear(color.getRedPremult(), color.getGreenPremult(), color.getBluePremult(), color.getAlpha(),
                clearDepth);
    }

    @Override
    public void blit(RTTexture source, RTTexture dest, int sx, int sy, int sx1, int sy1,
            int dx, int dy, int dx1, int dy1) {
        flushVertexBuffer();
        var src = (GPURenderTarget) source;
        var dst = dest == null ? target : (GPURenderTarget) dest;
        encoder.blit(src.handle(), dst.handle(), sx, sy, sx1, sy1, dx, dy, dx1, dy1);
    }

    private void uniform(int slot, ByteBuffer data, boolean dirty) {
        int remaining = data.remaining();
        if (remaining == 0)
            return;
        var buffer = uniforms[slot];
        if (buffer == null || buffer.capacity() < remaining) {
            if (buffer != null)
                buffer.close();
            int capacity = Math.max(256, nextPowerOfTwo(remaining));
            uniforms[slot] = buffer = device.createBuffer(UNIFORM, capacity);
            dirty = true;
        }
        if (dirty)
            buffer.upload(data);
        encoder.bindUniform(slot, buffer);
    }

    void bind(PureShaderLayout fragment, Layout layout, ByteBuffer vertexData, ByteBuffer fragmentData,
            GPUTexture[] images, Cull cull, boolean wireframe) {
        boolean quad = layout == Layout.QUAD && shader != null && shader.layout == fragment;
        HALPipelineState pipeline = quad ? shader.pipeline : null;
        if (pipeline == null) {
            pipeline = pipelines.computeIfAbsent(fragment.name(),
                    name -> device.createPipeline(layout == Layout.QUAD ? "PrismVertex" : "PhongVertex", name, layout));
            if (quad)
                shader.pipeline = pipeline;
        }
        encoder.bindPipeline(pipeline, layout == Layout.MESH ? Blend.SRC_OVER : blend, depth, cull, wireframe);
        if (quad) {
            boolean vertexDirty = uploadedTransformVersion != transformVersion;
            uniform(0, vertexData, vertexDirty);
            uploadedTransformVersion = transformVersion;
            boolean fragmentDirty = uploadedFragmentShader != shader || uploadedFragmentVersion != shader.version;
            uniform(1, fragmentData, fragmentDirty);
            if (fragmentData.remaining() > 0) {
                uploadedFragmentShader = shader;
                uploadedFragmentVersion = shader.version;
            }
        } else {
            // Invalidate quad uniform tracking so the next quad draw re-uploads its constants.
            uploadedTransformVersion = 0;
            uploadedFragmentShader = null;
            uploadedFragmentVersion = 0;
            uniform(0, vertexData, true);
            uniform(1, fragmentData, true);
        }
        for (int i = 0; i < fragment.samplers().size(); i++) {
            if (fragment.samplers().get(i).isEmpty())
                continue;
            var texture = images[i];
            if (texture == null)
                encoder.bindTexture(i, null, false, false);
            else
                encoder.bindTexture(i, texture.handle(),
                        layout == Layout.QUAD ? quadLinearFiltering[i] : texture.getLinearFiltering(),
                        texture.getWrapMode() == Texture.WrapMode.REPEAT);
        }
    }

    @Override
    protected void renderQuads(float[] coords, byte[] colors, int count) {
        long pos = 0;
        for (int v = 0, i = 0; v < count; v++) {
            stagingSegment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos, coords[i++]);
            stagingSegment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos + 4, coords[i++]);
            stagingSegment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos + 8, coords[i++]);
            int c = v * 4;
            stagingSegment.set(ValueLayout.JAVA_BYTE, pos + 12, colors[c]);
            stagingSegment.set(ValueLayout.JAVA_BYTE, pos + 13, colors[c + 1]);
            stagingSegment.set(ValueLayout.JAVA_BYTE, pos + 14, colors[c + 2]);
            stagingSegment.set(ValueLayout.JAVA_BYTE, pos + 15, colors[c + 3]);
            stagingSegment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos + 16, coords[i++]);
            stagingSegment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos + 20, coords[i++]);
            stagingSegment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos + 24, coords[i++]);
            stagingSegment.set(ValueLayout.JAVA_FLOAT_UNALIGNED, pos + 28, coords[i++]);
            pos += 32;
        }
        int byteCount = (int) pos;
        staging.limit(byteCount).position(0);
        int vertexOffset = 0;
        if (device.supportsStreamingVertexOffset()) {
            if (vertexCursor + byteCount > vertices.capacity()) {
                vertexCursor = 0;
                vertices.upload(staging, 0, true);
            } else {
                vertexOffset = vertexCursor;
                vertices.upload(staging, vertexOffset, vertexOffset == 0);
            }
            vertexCursor += byteCount;
        } else {
            vertices.upload(staging);
        }
        bind(shader.layout, Layout.QUAD, transform, shader.params, textures, Cull.NONE, false);
        encoder.drawIndexed(vertices, vertexOffset, indices, 0, count / 4 * 6, false);
    }

    @Override
    public void dispose() {
        if (isDisposed())
            return;
        super.dispose();
        vertexCursor = 0;
        uploadedTransformVersion = 0;
        uploadedFragmentShader = null;
        uploadedFragmentVersion = 0;
        scratchBuffer = null;
        for (var pipeline : pipelines.values())
            pipeline.close();
        pipelines.clear();
        for (var buffer : uniforms)
            if (buffer != null)
                buffer.close();
        vertices.close();
        indices.close();
    }
}
