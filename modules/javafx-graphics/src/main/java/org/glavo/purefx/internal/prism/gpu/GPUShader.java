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

import com.sun.prism.ps.Shader;
import org.glavo.purefx.internal.prism.hal.HALPipelineState;
import org.glavo.purefx.internal.prism.shader.PureShaderLayout;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

final class GPUShader implements Shader {
    private final GPUContext context;
    final PureShaderLayout layout;
    final ByteBuffer params;
    private final FloatBuffer floatParams;
    private final IntBuffer intParams;
    HALPipelineState pipeline;
    int version = 1;
    private boolean disposed;

    GPUShader(GPUContext context, PureShaderLayout layout) {
        this.context = context;
        this.layout = layout;
        params = GPUContext.bytes(layout.byteSize());
        floatParams = params.asFloatBuffer();
        intParams = params.asIntBuffer();
    }

    @Override
    public void enable() {
        context.shader = this;
    }

    @Override
    public void disable() {
        if (context.shader == this)
            context.shader = null;
    }

    @Override
    public void dispose() {
        disposed = true;
        pipeline = null;
    }

    @Override
    public boolean isValid() {
        return !disposed && !context.isDisposed();
    }

    private int offset(int id) {
        int offset = layout.offset(id);
        if (offset < 0)
            throw new IllegalArgumentException("Unknown parameter " + id + " in " + layout.name());
        return offset;
    }

    @Override
    public void setConstant(int id, int a) {
        params.putInt(offset(id), a);
        version++;
    }

    @Override
    public void setConstant(int id, int a, int b) {
        int o = offset(id);
        params.putInt(o, a).putInt(o + 4, b);
        version++;
    }

    @Override
    public void setConstant(int id, int a, int b, int c) {
        int o = offset(id);
        params.putInt(o, a).putInt(o + 4, b).putInt(o + 8, c);
        version++;
    }

    @Override
    public void setConstant(int id, int a, int b, int c, int d) {
        int o = offset(id);
        params.putInt(o, a).putInt(o + 4, b).putInt(o + 8, c).putInt(o + 12, d);
        version++;
    }

    @Override
    public void setConstant(int id, float a) {
        params.putFloat(offset(id), a);
        version++;
    }

    @Override
    public void setConstant(int id, float a, float b) {
        int o = offset(id);
        params.putFloat(o, a).putFloat(o + 4, b);
        version++;
    }

    @Override
    public void setConstant(int id, float a, float b, float c) {
        int o = offset(id);
        params.putFloat(o, a).putFloat(o + 4, b).putFloat(o + 8, c);
        version++;
    }

    @Override
    public void setConstant(int id, float a, float b, float c, float d) {
        int o = offset(id);
        params.putFloat(o, a).putFloat(o + 4, b).putFloat(o + 8, c).putFloat(o + 12, d);
        version++;
    }

    @Override
    public void setConstants(int id, IntBuffer buf, int off, int count) {
        intParams.put(offset(id) / 4, buf, buf.position() + off * 4, count * 4);
        version++;
    }

    @Override
    public void setConstants(int id, FloatBuffer buf, int off, int count) {
        floatParams.put(offset(id) / 4, buf, buf.position() + off * 4, count * 4);
        version++;
    }
}
