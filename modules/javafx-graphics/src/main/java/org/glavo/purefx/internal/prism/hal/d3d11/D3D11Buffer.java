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

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.COM.*;

final class D3D11Buffer extends D3D11Resource implements PureGPUBuffer {
    private final COM buffer;
    private final int capacity;
    private final Kind kind;
    private final MemorySegment constants;
    private final MemorySegment mapping = Arena.ofAuto().allocate(16, 8);
    int size;

    D3D11Buffer(D3D11Device device, Kind kind, int capacity) {
        super(device);
        this.kind = kind;
        this.capacity = capacity;
        if (capacity < 1 || kind == Kind.UNIFORM && capacity > 65536) {
            throw new IllegalArgumentException("Invalid D3D buffer size");
        }
        int bind = switch (kind) {
            case VERTEX -> 1;
            case INDEX -> 2;
            case UNIFORM -> 4;
        };
        int length = kind == Kind.UNIFORM ? (capacity + 15) & ~15 : capacity;
        constants = kind == Kind.UNIFORM ? MemorySegment.ofArray(new byte[length]) : null;
        try (var arena = Arena.ofConfined()) {
            buffer = create(CreateBuffer, device.ptr(), ints(arena, length, 2, bind, 0x10000, 0, 0), NULL);
        }
    }

    @Override
    public int capacity() {
        return capacity;
    }

    @Override
    public Kind kind() {
        return kind;
    }

    MemorySegment ptr(D3D11Device owner, Kind expected) {
        require(owner);
        if (expected != kind)
            throw new IllegalArgumentException("Expected " + expected + " buffer");
        return buffer.ptr();
    }

    @Override
    public void upload(ByteBuffer data) {
        require(device);
        if (data.remaining() > capacity)
            throw new IllegalArgumentException("Buffer upload exceeds capacity");
        var source = MemorySegment.ofBuffer(data);
        size = data.remaining();
        if (constants != null)
            constants.copyFrom(source);
        else
            write(source, false);
    }

    MemorySegment uniform(D3D11Device owner, int slot) {
        var result = ptr(owner, Kind.UNIFORM);
        write(constants, slot == 0);
        return result;
    }

    private void write(MemorySegment data, boolean vertexParams) {
        Map.check(device.context(), buffer.ptr(), 0, 4, 0, mapping); // WRITE_DISCARD
        try {
            var dest = mapped(mapping, data.byteSize());
            dest.copyFrom(data);
            if (vertexParams && size >= 64) {
                // Convert Prism's top row at -w and depth [-w,w] to the D3D clip volume.
                for (int i = 0; i < 16; i += 4) {
                    dest.set(JAVA_FLOAT, 16 + i, -data.get(JAVA_FLOAT_UNALIGNED, 16 + i));
                    float z = data.get(JAVA_FLOAT_UNALIGNED, 32 + i);
                    float w = data.get(JAVA_FLOAT_UNALIGNED, 48 + i);
                    dest.set(JAVA_FLOAT, 32 + i, (z + w) * 0.5f);
                }
            }
        } finally {
            Unmap.run(device.context(), buffer.ptr(), 0);
        }
    }

    @Override
    void destroy() {
        buffer.close();
    }
}
