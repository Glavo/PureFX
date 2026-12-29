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

import com.sun.prism.impl.BaseMesh;
import com.sun.prism.impl.Disposer;
import org.glavo.purefx.internal.prism.hal.HALBuffer;
import org.glavo.purefx.internal.prism.hal.HALDevice;

import java.nio.ByteOrder;

import static org.glavo.purefx.internal.prism.hal.HALBuffer.Kind.*;

final class GPUMesh extends BaseMesh {
    private static int count;
    private final GPUContext context;
    private final HALDevice device;
    private final Buffers buffers;
    private int indexCount;
    private boolean wide;

    private static final class Buffers implements Disposer.Record {
        HALBuffer vertices, indices;
        boolean disposed;

        @Override
        public void dispose() {
            if (disposed)
                return;
            disposed = true;
            if (vertices != null)
                vertices.close();
            if (indices != null)
                indices.close();
            count--;
        }
    }

    GPUMesh(GPUContext context) {
        super(new Buffers());
        this.context = context;
        this.device = context.device;
        buffers = (Buffers) disposerRecord;
        count++;
    }

    @Override
    public boolean buildNativeGeometry(float[] vertices, int length, short[] indices, int size) {
        return upload(vertices, length, null, indices, size);
    }

    @Override
    public boolean buildNativeGeometry(float[] vertices, int length, int[] indices, int size) {
        return upload(vertices, length, indices, null, size);
    }

    private boolean upload(float[] vertices, int length, int[] ints, short[] shorts, int size) {
        if (!isValid() || length == 0 || size == 0)
            return false;
        wide = ints != null;
        int vBytes = Math.multiplyExact(length, Float.BYTES);
        int iBytes = Math.multiplyExact(size, wide ? Integer.BYTES : Short.BYTES);
        if (buffers.vertices == null || buffers.vertices.capacity() < vBytes) {
            if (buffers.vertices != null)
                buffers.vertices.close();
            buffers.vertices = device.createBuffer(VERTEX, vBytes);
        }
        if (buffers.indices == null || buffers.indices.capacity() < iBytes) {
            if (buffers.indices != null)
                buffers.indices.close();
            buffers.indices = device.createBuffer(INDEX, iBytes);
        }
        int scratchSize = Math.max(vBytes, iBytes);
        try (var transientArena = context.transientScratchArena(scratchSize)) {
            var data = context.scratchBuffer(scratchSize, transientArena).order(ByteOrder.nativeOrder());
            data.asFloatBuffer().put(vertices, 0, length);
            buffers.vertices.upload(data.limit(vBytes));
            data.clear().limit(iBytes);
            if (wide)
                data.asIntBuffer().put(ints, 0, size);
            else
                data.asShortBuffer().put(shorts, 0, size);
            buffers.indices.upload(data);
        }
        indexCount = size;
        return true;
    }

    void draw() {
        device.encoder().drawIndexed(buffers.vertices, buffers.indices, 0, indexCount, wide);
    }

    @Override
    public boolean isValid() {
        return !buffers.disposed;
    }

    @Override
    public int getCount() {
        return count;
    }

    @Override
    public void dispose() {
        buffers.dispose();
    }
}
