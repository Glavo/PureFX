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

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.COM.*;

final class D3D11Program extends D3D11Resource implements PureGPUPipelineState {
    static final class Vertex {
        final MemorySegment code, input;
        final int stride;

        Vertex(D3D11Device device, String name, Layout layout) {
            boolean quad = layout == Layout.QUAD;
            stride = quad ? 32 : 36;
            int[] formats = quad ? new int[] { 6, 28, 16, 16 } : new int[] { 6, 16, 2 };
            int[] offsets = quad ? new int[] { 0, 12, 16, 24 } : new int[] { 0, 12, 20 };
            try (var arena = Arena.ofConfined()) {
                var dxbc = arena.allocateFrom(JAVA_BYTE, DXBC.shader(name, true));
                code = device.keep(create(CreateVertexShader, device.ptr(), dxbc, dxbc.byteSize(), NULL));
                long size = ADDRESS.byteSize() + 24;
                var fields = arena.allocate(size * formats.length, ADDRESS.byteAlignment());
                var semantic = arena.allocateFrom("TEXCOORD");
                for (int i = 0; i < formats.length; i++) {
                    fields.set(ADDRESS, i * size, semantic);
                    MemorySegment.copy(ints(arena, i, formats[i], 0, offsets[i], 0, 0), 0,
                            fields, i * size + ADDRESS.byteSize(), 24);
                }
                input = device
                        .keep(create(CreateInputLayout, device.ptr(), fields, formats.length, dxbc, dxbc.byteSize()));
            }
        }
    }

    final Vertex vertex;
    final COM pixel;
    private final Layout layout;

    D3D11Program(D3D11Device device, Vertex vertex, String fragment, Layout layout) {
        super(device);
        this.vertex = vertex;
        this.layout = layout;
        try (var arena = Arena.ofConfined()) {
            var dxbc = arena.allocateFrom(JAVA_BYTE, DXBC.shader(fragment, false));
            pixel = create(CreatePixelShader, device.ptr(), dxbc, dxbc.byteSize(), NULL);
        }
    }

    @Override
    public Layout layout() {
        return layout;
    }

    @Override
    void destroy() {
        pixel.close();
    }
}
