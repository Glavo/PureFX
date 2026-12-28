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

import org.glavo.purefx.internal.prism.hal.PureGPUBuffer;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.prism.hal.metal.MetalCalls.*;

final class MetalBuffer extends MetalResource implements PureGPUBuffer {
    private final Kind kind;
    private final int capacity;
    private MemorySegment handle = NULL;
    private MemorySegment transformed = NULL;
    int length;

    MetalBuffer(MetalDevice device, Kind kind, int capacity) {
        super(device);
        if (capacity < 1)
            throw new IllegalArgumentException("Empty Metal buffer");
        this.kind = Objects.requireNonNull(kind);
        this.capacity = capacity;
    }

    @Override
    public Kind kind() {
        return kind;
    }

    @Override
    public int capacity() {
        return capacity;
    }

    @Override
    public void upload(ByteBuffer data) {
        check(device);
        int bytes = data.remaining();
        if (bytes == 0 || bytes > capacity)
            throw new IllegalArgumentException("Invalid Metal buffer upload size");
        // In-flight command buffers retain their own references to the previous storage.
        var next = buffer(device.handle, bytes);
        try {
            ptr(next, "contents").reinterpret(bytes).copyFrom(MemorySegment.ofBuffer(data));
        } catch (Throwable failure) {
            release(next);
            throw failure;
        }
        destroy();
        length = bytes;
        handle = next;
        transformed = NULL;
    }

    MemorySegment handle(MetalDevice owner, Kind expected) {
        check(owner);
        if (expected != kind || handle.address() == 0)
            throw new IllegalArgumentException("Missing " + expected + " data");
        return handle;
    }

    MemorySegment vertexUniforms(MetalDevice owner) {
        var original = handle(owner, Kind.UNIFORM);
        if (length < 64)
            throw new IllegalArgumentException("Missing MVP");
        if (transformed.address() == 0) {
            transformed = buffer(device.handle, length);
            var output = ptr(transformed, "contents").reinterpret(length);
            output.copyFrom(ptr(original, "contents").reinterpret(length));
            convertProjection(output.asByteBuffer().order(ByteOrder.nativeOrder()));
        }
        return transformed;
    }

    /// Converts the first four row vectors to Metal clip space while preserving world and normal transforms.
    static void convertProjection(ByteBuffer data) {
        for (int i = 0; i < 16; i += 4) {
            data.putFloat(i + 16, -data.getFloat(i + 16));
            data.putFloat(i + 32, 0.5f * (data.getFloat(i + 32) + data.getFloat(i + 48)));
        }
    }

    @Override
    void destroy() {
        release(transformed);
        release(handle);
    }
}
