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

package org.glavo.purefx.internal.prism.hal.vulkan;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import org.glavo.purefx.internal.prism.hal.PureGPUBuffer;

/// Uploads have immutable offsets until the owning fence retires.
final class VulkanBuffer implements PureGPUBuffer {
    final VulkanDevice device;
    private final Kind kind;
    private final int capacity;
    private byte[] data;
    private long serial = -1;
    private boolean closed;
    int size;
    long handle, offset;

    VulkanBuffer(VulkanDevice device, Kind kind, int capacity) {
        if (capacity <= 0)
            throw new IllegalArgumentException("Empty buffer");
        this.device = device;
        this.kind = kind;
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
    public void upload(ByteBuffer src) {
        device.resources.checkOpen();
        if (closed || src.remaining() > capacity)
            throw new IllegalStateException("Invalid buffer upload");
        if (data == null || data.length < src.remaining())
            data = new byte[src.remaining()];
        size = src.remaining();
        src.get(src.position(), data, 0, size);
        serial = -1;
    }

    void stage(VulkanDevice owner, Kind expected, boolean projection) {
        if (closed || size == 0 || owner != device || kind != expected)
            throw new IllegalStateException("Invalid Vulkan buffer");
        if (serial == device.serial)
            return;
        var ring = kind == Kind.UNIFORM ? device.frame.uniforms : device.frame.instances;
        var buffer = ring.reserve(size);
        handle = buffer.handle;
        offset = ring.offset;
        var bytes = buffer.pixels.asSlice(offset, size);
        bytes.copyFrom(MemorySegment.ofArray(data).asSlice(0, size));
        if (projection) {
            // Map Prism's clip-space Z from [-W, W] to Vulkan's [0, W].
            for (int i = 32; i < 48; i += 4) {
                var f = java.lang.foreign.ValueLayout.JAVA_FLOAT;
                bytes.set(f, i, 0.5f * (bytes.get(f, i) + bytes.get(f, i + 16)));
            }
        }
        serial = device.serial;
    }

    @Override
    public void close() {
        if (closed)
            return;
        device.resources.release(this);
        closed = true;
        data = null;
    }
}
