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

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.*;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.List;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;

final class GLDevice implements HALDevice {
    static final int MAX_STAGING_BYTES = 256 << 10;
    final GLPlatform platform;
    final GLBindings gl;
    final ResourceLifecycleTracker resources = new ResourceLifecycleTracker();
    final GPUAdapterInfo info;
    final GLCommandEncoder encoder;
    final ProgramBinaryCache cache;
    final MemorySegment scratch;
    final int[] samplers = new int[4];
    final int[] vaos = new int[2];
    private final HashMap<String, Integer> vertexShaders = new HashMap<>();
    @Nullable GLSurface currentSurface;

    private final Arena arena;
    private Arena stagingArena;
    private MemorySegment staging = MemorySegment.NULL;
    private boolean closed;

    GLDevice(GLPlatform platform) {
        this.platform = platform;
        gl = new GLBindings(platform);
        arena = Arena.ofConfined();
        try {
            scratch = arena.allocate(JAVA_INT);
            info = new GPUAdapterInfo(string(GL_VENDOR), string(GL_RENDERER), string(GL_VERSION),
                    integer(GL_MAX_TEXTURE_SIZE), integer(GL_MAX_SAMPLES), platform.isGLES());
            boolean binary = gl.hasProgramBinarySymbols() && (platform.isGLES()
                    || integer(0x821B) > 4 || integer(0x821B) == 4 && integer(0x821C) >= 1
                    || extension("GL_ARB_get_program_binary")) && integer(GL_NUM_PROGRAM_BINARY_FORMATS) > 0;
            cache = new ProgramBinaryCache(info.gles() ? "gles" : "gl",
                    info.vendor() + "/" + info.renderer(), info.version(), binary);

            gl.pixelStorei(GL_PACK_ALIGNMENT, 1);
            gl.pixelStorei(GL_UNPACK_ALIGNMENT, 1);
            gl.frontFace(GL_CW);
            gl.depthFunc(GL_LEQUAL);
            gl.blendEquationSeparate(GL_FUNC_ADD, GL_FUNC_ADD);
            for (int i = 0; i < samplers.length; i++) {
                gl.genSamplers(1, scratch);
                int sampler = samplers[i] = scratch.get(JAVA_INT, 0);
                int filter = (i & 1) == 0 ? GL_NEAREST : GL_LINEAR;
                int wrap = (i & 2) == 0 ? GL_CLAMP_TO_EDGE : GL_REPEAT;
                gl.samplerParameteri(sampler, GL_TEXTURE_MIN_FILTER, filter);
                gl.samplerParameteri(sampler, GL_TEXTURE_MAG_FILTER, filter);
                gl.samplerParameteri(sampler, GL_TEXTURE_WRAP_S, wrap);
                gl.samplerParameteri(sampler, GL_TEXTURE_WRAP_T, wrap);
            }
            for (int i = 0; i < vaos.length; i++) {
                gl.genVertexArrays(1, scratch);
                vaos[i] = scratch.get(JAVA_INT, 0);
                gl.bindVertexArray(vaos[i]);
                for (int j = 0; j < (i == 0 ? 4 : 3); j++)
                    gl.enableVertexAttribArray(j);
            }
            checkError("Initialize device");
            encoder = new GLCommandEncoder(this);
        } catch (RuntimeException | Error failure) {
            // The caller destroys the entire context on initialization failure.
            arena.close();
            throw failure;
        }
    }

    int integer(int key) {
        gl.getIntegerv(key, scratch);
        return scratch.get(JAVA_INT, 0);
    }

    private String string(int key) {
        var address = gl.getString(key);
        return address.address() == 0 ? "" : address.reinterpret(4096).getString(0);
    }

    private boolean extension(String name) {
        int count = integer(GL_NUM_EXTENSIONS);
        for (int i = 0; i < count; i++) {
            var address = gl.getStringi(GL_EXTENSIONS, i);
            if (address.address() != 0 && name.equals(address.reinterpret(1024).getString(0)))
                return true;
        }
        return false;
    }

    void checkError(String operation) {
        int error = gl.getError();
        if (error != GL_NO_ERROR)
            throw new IllegalStateException(operation + " failed with GL error 0x" + Integer.toHexString(error));
    }

    /// Allocates a transient confined arena for staging requests exceeding the resident cap.
    @Nullable Arena transientStagingArena(long bytes) {
        return bytes > MAX_STAGING_BYTES ? Arena.ofConfined() : null;
    }

    MemorySegment stage(long bytes, @Nullable Arena transientArena) {
        if (transientArena != null) {
            return transientArena.allocate(bytes, 16);
        }
        if (staging.byteSize() < bytes) {
            var next = Arena.ofConfined();
            try {
                staging = next.allocate(Math.max(65536, bytes), 16);
            } catch (RuntimeException | Error failure) {
                next.close();
                throw failure;
            }
            if (stagingArena != null)
                stagingArena.close();
            stagingArena = next;
        }
        return staging.asSlice(0, bytes);
    }

    MemorySegment id(int value) {
        scratch.set(JAVA_INT, 0, value);
        return scratch;
    }

    int vertexShader(String source) {
        Integer cached = vertexShaders.get(source);
        if (cached != null)
            return cached;
        int shader = GLPipelineState.compileShader(gl, this, GL_VERTEX_SHADER, source);
        vertexShaders.put(source, shader);
        return shader;
    }

    void makeDeviceContextCurrent() {
        platform.makeDeviceContextCurrent();
        currentSurface = null;
        if (encoder != null)
            encoder.invalidateState();
    }

    @Override
    public GPUAdapterInfo info() {
        return info;
    }

    @Override
    public HALCommandEncoder encoder() {
        return encoder;
    }

    @Override
    public HALTexture createTexture(HALTexture.Format format, int width, int height,
            boolean renderTarget, int samples) {
        resources.checkOpen();
        if (width <= 0 || height <= 0 || width > info.maxTextureSize() || height > info.maxTextureSize())
            throw new IllegalArgumentException("Invalid texture size " + width + "x" + height);
        if (samples < 0 || samples > info.maxSamples() || samples > 1 && !renderTarget)
            throw new IllegalArgumentException("Invalid sample count " + samples);
        return resources.track(new GLTexture(this, format, width, height, renderTarget, Math.max(1, samples)));
    }

    @Override
    public HALSurface createSurface(NativeHandleCapability handle, int width, int height) {
        resources.checkOpen();
        return resources.track(new GLSurface(this, handle, width, height));
    }

    @Override
    public HALBuffer createBuffer(HALBuffer.Kind kind, int capacity) {
        resources.checkOpen();
        return resources.track(new GLBuffer(this, kind, capacity));
    }

    @Override
    public HALPipelineState createPipeline(String vertex, String fragment,
            HALPipelineState.Layout layout, List<String> samplers) {
        resources.checkOpen();
        return resources.track(new GLPipelineState(this, vertex, fragment, layout, samplers));
    }

    @Override
    public void close() {
        if (closed)
            return;
        resources.checkOpen();
        closed = true;
        try {
            gl.finish();
            gl.useProgram(0);
            gl.bindVertexArray(0);
            gl.bindFramebuffer(GL_FRAMEBUFFER, 0);
            resources.close();
            for (int shader : vertexShaders.values())
                gl.deleteShader(shader);
            vertexShaders.clear();
            for (int vao : vaos)
                gl.deleteVertexArrays(1, id(vao));
            for (int sampler : samplers)
                gl.deleteSamplers(1, id(sampler));
        } finally {
            if (stagingArena != null)
                stagingArena.close();
            arena.close();
            platform.close();
        }
    }
}
