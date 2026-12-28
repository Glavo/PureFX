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

import org.glavo.purefx.internal.prism.hal.PureGPUPipelineState;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.prism.hal.metal.MetalCalls.*;

final class MetalPipeline extends MetalResource implements PureGPUPipelineState {
    /// Internal framebuffer operations use a vertex-ID triangle, including scissored depth clears.
    static final String TRANSFER = """
            #include <metal_stdlib>
            using namespace metal;
            struct TransferOut { float4 position [[position]]; float2 uv; };
            vertex TransferOut transferVertex(uint id [[vertex_id]], constant float4& uv [[buffer(0)]]) {
                float2 p = float2((id << 1) & 2, id & 2);
                TransferOut result;
                result.position = float4(p.x * 2 - 1, 1 - p.y * 2, 1, 1);
                result.uv = uv.xy + p * uv.zw;
                return result;
            }
            fragment float4 transferCopy(TransferOut v [[stage_in]], texture2d<float> src [[texture(0)]],
                                         sampler state [[sampler(0)]]) {
                return src.sample(state, v.uv, level(0.0f));
            }
            fragment float4 transferClear(constant float4& color [[buffer(0)]]) { return color; }
            """;

    private record Key(long format, int samples, boolean depth, Blend blend) {}

    private final HashMap<Key, MemorySegment> states = new HashMap<>();
    private final Layout layout;
    private final MemorySegment vertex, fragment;
    final int textureMask;
    final boolean usesUniforms;
    private final boolean transfer;

    MetalPipeline(MetalDevice device, String vertexName, String fragmentName, Layout layout) {
        super(device);
        this.layout = layout;
        transfer = vertexName.startsWith("$");
        if (transfer) {
            vertex = device.function("$vertex", "transferVertex");
            fragment = device.function(fragmentName, fragmentName.substring(1));
            textureMask = 0;
            usesUniforms = false;
        } else {
            vertex = device.function(vertexName, "vertexMain");
            fragment = device.function(fragmentName, "fragmentMain");
            var info = PureShaderCatalog.get(fragmentName);
            int mask = 0;
            for (int i = 0; i < info.samplers().size(); i++) {
                if (!info.samplers().get(i).isEmpty())
                    mask |= 1 << i;
            }
            textureMask = mask;
            usesUniforms = info.byteSize() != 0;
        }
    }

    @Override
    public Layout layout() {
        return layout;
    }

    MemorySegment state(long format, int samples, boolean depth, Blend blend) {
        check(device);
        return states.computeIfAbsent(new Key(format, samples, depth, blend), this::compile);
    }

    private static void attribute(MemorySegment attributes, int index, int format, int offset) {
        var attr = at(attributes, index);
        property(attr, "setFormat:", format);
        property(attr, "setOffset:", offset);
        property(attr, "setBufferIndex:", 1);
    }

    private void configureVertices(MemorySegment desc) {
        var vertexDesc = descriptor("MTLVertexDescriptor");
        try {
            var attrs = ptr(vertexDesc, "attributes");
            attribute(attrs, 0, 30, 0); // float3
            if (layout == Layout.QUAD) {
                attribute(attrs, 1, 9, 12); // normalized uchar4
                attribute(attrs, 2, 29, 16);
                attribute(attrs, 3, 29, 24);
            } else {
                attribute(attrs, 1, 29, 12); // float2
                attribute(attrs, 2, 31, 20); // float4
            }
            var stream = at(ptr(vertexDesc, "layouts"), 1);
            property(stream, "setStride:", layout == Layout.QUAD ? 32 : 36);
            property(stream, "setStepFunction:", 1);
            property(stream, "setStepRate:", 1);
            send(desc, "setVertexDescriptor:", vertexDesc);
        } finally {
            release(vertexDesc);
        }
    }

    private MemorySegment compile(Key key) {
        try (var arena = Arena.ofConfined(); var ignored = pool()) {
            var desc = descriptor("MTLRenderPipelineDescriptor");
            try {
                if (!transfer)
                    configureVertices(desc);
                send(desc, "setVertexFunction:", vertex);
                send(desc, "setFragmentFunction:", fragment);
                property(desc, responds(desc, "setRasterSampleCount:") ? "setRasterSampleCount:" : "setSampleCount:",
                        key.samples);
                if (key.depth)
                    property(desc, "setDepthAttachmentPixelFormat:", 252);
                var color = at(ptr(desc, "colorAttachments"), 0);
                property(color, "setPixelFormat:", key.format);
                if (key.blend != Blend.SRC) {
                    set(color, "setBlendingEnabled:", true);
                    int src = switch (key.blend) {
                        case CLEAR, DST_IN, DST_OUT -> 0;
                        case SRC_IN -> 8;
                        default -> 1;
                    };
                    int dst = switch (key.blend) {
                        case ADD -> 1;
                        case DST_IN -> 4;
                        case DST_OUT, SRC_OVER -> 5;
                        default -> 0;
                    };
                    property(color, "setSourceRGBBlendFactor:", src);
                    property(color, "setSourceAlphaBlendFactor:", src);
                    property(color, "setDestinationRGBBlendFactor:", dst);
                    property(color, "setDestinationAlphaBlendFactor:", dst);
                }
                var error = arena.allocate(ADDRESS);
                return checked(ptr(device.handle, "newRenderPipelineStateWithDescriptor:error:", desc, error),
                        error, "Metal pipeline");
            } finally {
                release(desc);
            }
        }
    }

    @Override
    void destroy() {
        states.values().forEach(MetalCalls::release);
        states.clear();
    }
}
