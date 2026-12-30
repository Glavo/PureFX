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

import org.glavo.purefx.internal.prism.hal.HALBuffer;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;

final class GLBuffer extends GLResource implements HALBuffer {
    private final Kind kind;
    private final int[] names;
    private final int capacity;
    private int slot;
    private final int uploadTarget;
    private final ByteBuffer parameters;
    int size;
    long revision;

    GLBuffer(GLDevice device, Kind kind, int capacity) {
        super(device);
        if (capacity <= 0)
            throw new IllegalArgumentException("Empty GL buffer");
        this.capacity = capacity;
        this.kind = kind;
        uploadTarget = gl.profile.uniformBlocks ? GL_COPY_WRITE_BUFFER : GL_ARRAY_BUFFER;
        if (!gl.profile.uniformBlocks && kind == Kind.UNIFORM) {
            parameters = ByteBuffer.allocateDirect(capacity);
            names = new int[0];
            return;
        }
        parameters = null;
        names = new int[kind == Kind.UNIFORM ? 3 : 1];
        try {
            for (int i = 0; i < names.length; i++) {
                gl.genBuffers(1, device.scratch);
                int id = names[i] = device.scratch.get(JAVA_INT, 0);
                gl.bindBuffer(uploadTarget, id);
                gl.bufferData(uploadTarget, capacity, MemorySegment.NULL, GL_STREAM_DRAW);
            }
            device.checkError("Create GL buffer");
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    @Override
    public Kind kind() {
        return kind;
    }

    @Override
    public int capacity() {
        return capacity;
    }

    int handle(GLDevice owner, Kind expected) {
        require(owner);
        if (kind != expected)
            throw new IllegalArgumentException("Expected " + expected + " buffer");
        return names[slot];
    }

    MemorySegment parameters(GLDevice owner) {
        require(owner);
        if (parameters == null)
            throw new IllegalArgumentException("Expected a uniform buffer");
        return MemorySegment.ofBuffer(parameters);
    }

    @Override
    public void upload(ByteBuffer data) {
        require(device);
        int bytes = data.remaining();
        if (bytes > capacity)
            throw new IllegalArgumentException("GL buffer upload exceeds capacity");
        if (parameters != null) {
            parameters.clear().put(data.duplicate()).flip();
            revision++;
            return;
        }
        var source = MemorySegment.ofBuffer(data);
        boolean needsStaging = !source.isNative();
        try (var transientArena = needsStaging ? device.transientStagingArena(bytes) : null) {
            if (needsStaging) {
                var staging = device.stage(bytes, transientArena);
                staging.copyFrom(source);
                source = staging;
            }
            slot = (slot + 1) % names.length;
            gl.bindBuffer(uploadTarget, names[slot]);
            if (kind != Kind.INDEX) {
                if (bytes != 0)
                    gl.bufferData(uploadTarget, bytes, source, GL_STREAM_DRAW);
            } else if (bytes == capacity) {
                gl.bufferData(uploadTarget, bytes, source, GL_STREAM_DRAW);
            } else if (bytes != 0) {
                gl.bufferSubData(uploadTarget, 0, bytes, source);
            }
            size = bytes;
        }
    }

    @Override
    void destroy() {
        for (int name : names) {
            if (name != 0) {
                if (device.encoder != null)
                    device.encoder.forgetBuffer(name);
                gl.deleteBuffers(1, device.id(name));
            }
        }
    }
}
