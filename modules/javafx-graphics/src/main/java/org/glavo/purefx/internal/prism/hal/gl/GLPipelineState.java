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

import org.glavo.purefx.internal.prism.hal.HALPipelineState;

import java.lang.foreign.Arena;
import java.util.List;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;

final class GLPipelineState extends GLResource implements HALPipelineState {
    private final Layout layout;
    final int program;
    final GLUniforms uniforms;

    GLPipelineState(GLDevice device, String vertex, String fragment, Layout layout, List<String> samplers) {
        super(device);
        this.layout = layout;
        program = gl.createProgram();
        if (program == 0)
            throw new IllegalStateException("Cannot create OpenGL program");
        try {
            if (device.cache.isEnabled()) {
                String key = device.cache.programKey(layout.name(), vertex, fragment);
                if (!loadBinary(key)) {
                    gl.programParameteri(program, GL_PROGRAM_BINARY_RETRIEVABLE_HINT, 1);
                    link(vertex, fragment);
                    saveBinary(key);
                }
            } else {
                link(vertex, fragment);
            }
            try (var local = Arena.ofConfined()) {
                if (gl.profile.uniformBlocks) {
                    uniforms = null;
                    int vertexIndex = gl.getUniformBlockIndex(program, local.allocateFrom("VertexParams"));
                    if (vertexIndex != GL_INVALID_INDEX)
                        gl.uniformBlockBinding(program, vertexIndex, 0);
                    int fragmentIndex = gl.getUniformBlockIndex(program, local.allocateFrom("FragmentParams"));
                    if (fragmentIndex != GL_INVALID_INDEX)
                        gl.uniformBlockBinding(program, fragmentIndex, 1);
                } else {
                    uniforms = new GLUniforms(gl, program, parameter(GL_ACTIVE_UNIFORMS), local);
                }
                gl.useProgram(program);
                try {
                    for (int i = 0; i < samplers.size(); i++) {
                        String name = samplers.get(i);
                        if (name.isEmpty())
                            continue;
                        int location = gl.getUniformLocation(program, local.allocateFrom(name));
                        if (location >= 0)
                            gl.uniform1i(location, i);
                    }
                } finally {
                    device.encoder.restoreProgram();
                }
            }
            device.checkError("Bind shader resources");
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    @Override
    public Layout layout() {
        return layout;
    }

    private boolean loadBinary(String key) {
        var entry = device.cache.load(key);
        if (entry == null)
            return false;
        try (var local = Arena.ofConfined()) {
            var binary = local.allocateFrom(JAVA_BYTE, entry.bytes());
            gl.programBinary(program, entry.format(), binary, entry.bytes().length);
            // A driver upgrade may invalidate a previously advertised binary format.
            return gl.getError() == GL_NO_ERROR && parameter(GL_LINK_STATUS) != 0;
        }
    }

    private void saveBinary(String key) {
        int length = parameter(GL_PROGRAM_BINARY_LENGTH);
        if (length <= 0 || length > ProgramBinaryCache.MAX_BYTES)
            return;
        try (var local = Arena.ofConfined()) {
            var written = local.allocate(JAVA_INT);
            var format = local.allocate(JAVA_INT);
            var binary = local.allocate(length);
            gl.getProgramBinary(program, length, written, format, binary);
            int actual = written.get(JAVA_INT, 0);
            if (gl.getError() == GL_NO_ERROR && actual > 0 && actual <= length) {
                device.cache.save(key, format.get(JAVA_INT, 0), binary.asSlice(0, actual).toArray(JAVA_BYTE));
            }
        }
    }

    private int parameter(int key) {
        gl.getProgramiv(program, key, device.scratch);
        return device.scratch.get(JAVA_INT, 0);
    }

    private void link(String vertex, String fragment) {
        gl.attachShader(program, device.vertexShader(vertex));
        int fs = compileShader(gl, device, GL_FRAGMENT_SHADER, fragment);
        try {
            gl.attachShader(program, fs);
        } finally {
            gl.deleteShader(fs);
        }
        if (!gl.profile.modern) {
            try (var local = Arena.ofConfined()) {
                for (int i = 0; i < (layout == Layout.QUAD ? 4 : 3); i++)
                    gl.bindAttribLocation(program, i, local.allocateFrom("a" + i));
            }
        }
        gl.linkProgram(program);
        if (parameter(GL_LINK_STATUS) == 0) {
            try (var local = Arena.ofConfined()) {
                int size = Math.max(256, parameter(GL_INFO_LOG_LENGTH));
                var log = local.allocate(size);
                gl.getProgramInfoLog(program, size, NULL, log);
                throw new IllegalStateException("Program link failed: " + log.getString(0));
            }
        }
    }

    static int compileShader(GLBindings gl, GLDevice device, int type, String source) {
        int shader = gl.createShader(type);
        try (var local = Arena.ofConfined()) {
            var ptr = local.allocateFrom(ADDRESS, local.allocateFrom(source));
            gl.shaderSource(shader, 1, ptr, NULL);
            gl.compileShader(shader);
            gl.getShaderiv(shader, GL_COMPILE_STATUS, device.scratch);
            if (device.scratch.get(JAVA_INT, 0) == 0) {
                gl.getShaderiv(shader, GL_INFO_LOG_LENGTH, device.scratch);
                int size = Math.max(256, device.scratch.get(JAVA_INT, 0));
                var log = local.allocate(size);
                gl.getShaderInfoLog(shader, size, NULL, log);
                throw new IllegalStateException("Shader compile failed: " + log.getString(0) + "\n" + source);
            }
            return shader;
        } catch (RuntimeException | Error failure) {
            gl.deleteShader(shader);
            throw failure;
        }
    }

    @Override
    void destroy() {
        device.encoder.forget(this);
        gl.deleteProgram(program);
    }
}
