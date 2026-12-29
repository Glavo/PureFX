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
import org.glavo.purefx.internal.prism.hal.HALBuffer;

/// Uploads have immutable offsets until the owning fence retires.
final class VulkanBuffer implements HALBuffer {
    final VulkanDevice device;
    private final Kind kind;
    private final int capacity;
    private byte[] data;
    private MappedBuffer persistent;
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
        if (kind == Kind.INDEX && persistent != null) {
            var old = persistent;
            persistent = null;
            device.dispose(old::close);
        }
        if (data == null || data.length < src.remaining())
            data = new byte[src.remaining()];
        size = src.remaining();
        src.get(src.position(), data, 0, size);
        serial = -1;
    }

    void stage(VulkanDevice owner, Kind expected, boolean projection) {
        if (closed || size == 0 || owner != device || kind != expected)
            throw new IllegalStateException("Invalid Vulkan buffer");
        if (kind == Kind.INDEX) {
            if (persistent != null && serial != -1) {
                handle = persistent.handle;
                offset = 0;
                return;
            }
            persistent = new MappedBuffer(device, size, 128 | 64 | 1);
            persistent.pixels.asSlice(0, size).copyFrom(MemorySegment.ofArray(data).asSlice(0, size));
            handle = persistent.handle;
            offset = 0;
            serial = device.serial;
            return;
        }
        if (serial == device.serial)
            return;
        var ring = kind == Kind.UNIFORM ? device.frame.uniforms : device.frame.instances;
        var buffer = ring.reserve(size);
        handle = buffer.handle;
        offset = ring.offset;
        var bytes = buffer.pixels.asSlice(offset, size);
        var src = MemorySegment.ofArray(data);
        bytes.copyFrom(src.asSlice(0, size));
        if (projection && size >= 64) {
            // Read from CPU staging memory instead of write-combined GPU memory.
            var unaligned = java.lang.foreign.ValueLayout.JAVA_FLOAT_UNALIGNED;
            var f = java.lang.foreign.ValueLayout.JAVA_FLOAT;
            for (int i = 32; i < 48; i += 4) {
                bytes.set(f, i, 0.5f * (src.get(unaligned, i) + src.get(unaligned, i + 16)));
            }
        }
        serial = device.serial;
    }

    @Override
    public void close() {
        if (closed)
            return;
        if (persistent != null) {
            var old = persistent;
            persistent = null;
            device.dispose(old::close);
        }
        device.resources.release(this);
        closed = true;
        data = null;
    }
}
