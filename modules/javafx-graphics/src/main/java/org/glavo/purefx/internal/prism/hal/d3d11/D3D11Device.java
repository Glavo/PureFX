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

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.*;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.COM.*;

final class D3D11Device implements HALDevice {
    static final long MAX_STAGING_BYTES = 256L << 10;
    final ResourceLifecycleTracker resources = new ResourceLifecycleTracker();
    private final COM device, immediate;
    private final GPUAdapterInfo info;
    final Encoder commands;
    private final ArrayList<COM> states = new ArrayList<>();
    private final EnumMap<HALPipelineState.Layout, D3D11Program.Vertex> vertices = new EnumMap<>(
            HALPipelineState.Layout.class);
    private @Nullable D3D11Program prewarmedSolidColor;
    final MemorySegment[] samplers = new MemorySegment[4];
    final MemorySegment[] blends = new MemorySegment[HALPipelineState.Blend.values().length];
    final MemorySegment[] rasters = new MemorySegment[6];
    final MemorySegment[] depths = new MemorySegment[3];
    final MemorySegment box = Arena.ofAuto().allocate(24, 4);
    private @Nullable Arena stagingArena;
    private MemorySegment staging = MemorySegment.NULL;
    private final boolean warp;
    private boolean closed;

    D3D11Device(boolean warp) {
        this.warp = warp;
        try (var arena = Arena.ofConfined()) {
            var out = arena.allocate(ADDRESS);
            var context = arena.allocate(ADDRESS);
            D3D11CreateDevice.checked(D3D11CreateDevice.result(NULL, warp ? 5 : 1, NULL, 32,
                    ints(arena, 0xb000), 1, 7, out, NULL, context));
            device = new COM(out.get(ADDRESS, 0));
            immediate = new COM(context.get(ADDRESS, 0));
        }
        try (var arena = Arena.ofConfined()) {
            info = describe(arena, warp);
            createStates(arena);
            commands = new Encoder(this);
            // Detect compiler and feature-level incompatibilities and keep the warmed shader for first use.
            prewarmedSolidColor = (D3D11Program) createPipeline("PrismVertex", "Solid_Color",
                    HALPipelineState.Layout.QUAD);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    private GPUAdapterInfo describe(Arena arena, boolean warp) {
        int samples = 1;
        var quality = arena.allocate(JAVA_INT);
        for (int n : new int[] { 4, 2 }) {
            if (supportsSamples(87, n, quality) && supportsSamples(45, n, quality)) {
                samples = n;
                break;
            }
        }
        String vendor = "Microsoft", renderer = "WARP";
        if (!warp) {
            try (var factory = create(CreateDXGIFactory1, D3D11SwapchainDesc.DISCARD.factoryID(arena))) {
                var out = arena.allocate(ADDRESS);
                EnumAdapters1.checked(EnumAdapters1.result(factory.ptr(), 0, out));
                try (var adapter = new COM(out.get(ADDRESS, 0))) {
                    var desc = arena.allocate(312, 8);
                    GetDesc1.check(adapter.ptr(), desc);
                    renderer = desc.asSlice(0, 256).getString(0, StandardCharsets.UTF_16LE).strip();
                    vendor = "0x" + Integer.toHexString(desc.get(JAVA_INT, 256));
                }
            }
        }
        return new GPUAdapterInfo(vendor, renderer, "D3D11 feature level 11_0", 16384, samples, false);
    }

    private boolean supportsSamples(int format, int count, MemorySegment quality) {
        return CheckMultisampleQualityLevels.result(ptr(), format, count, quality) >= 0 && quality.get(JAVA_INT, 0) > 0;
    }

    MemorySegment keep(COM state) {
        states.add(state);
        return state.ptr();
    }

    private void createStates(Arena arena) {
        for (int i = 0; i < samplers.length; i++) {
            int filter = (i & 1) == 0 ? 0 : 0x15;
            int wrap = (i & 2) == 0 ? 3 : 1;
            samplers[i] = keep(create(CreateSamplerState, ptr(),
                    ints(arena, filter, wrap, wrap, wrap, 0, 1, 1, 0, 0, 0, 0, 0, 0)));
        }
        for (var blend : HALPipelineState.Blend.values()) {
            int zero = 1, one = 2, srcAlpha = 5, inverseAlpha = 6, dstAlpha = 7;
            int src = switch (blend) {
                case CLEAR, DST_IN, DST_OUT -> zero;
                case SRC_IN -> dstAlpha;
                default -> one;
            };
            int dst = switch (blend) {
                case ADD -> one;
                case DST_IN -> srcAlpha;
                case DST_OUT, SRC_OVER -> inverseAlpha;
                default -> zero;
            };
            var desc = arena.allocate(264, 4);
            MemorySegment.copy(ints(arena, 1, src, dst, 1, src, dst, 1, 15), 0, desc, 8, 32);
            blends[blend.ordinal()] = keep(create(CreateBlendState, ptr(), desc));
        }
        for (int i = 0; i < depths.length; i++) {
            int enable = i == 0 ? 0 : 1;
            depths[i] = keep(create(CreateDepthStencilState, ptr(),
                    ints(arena, enable, enable, i == 2 ? 8 : 4, 0, 0xffff, 1, 1, 1, 8, 1, 1, 1, 8)));
        }
        for (int i = 0; i < rasters.length; i++) {
            rasters[i] = keep(create(CreateRasterizerState, ptr(),
                    ints(arena, i > 2 ? 2 : 3, i % 3 + 1, 1, 0, 0, 0, 1, 1, 1, 0)));
        }
    }

    MemorySegment ptr() {
        return device.ptr();
    }

    MemorySegment context() {
        return immediate.ptr();
    }

    @Override
    public GPUAdapterInfo info() {
        return info;
    }

    @Override
    public boolean supportsStreamingVertexOffset() {
        return true;
    }

    /// Allocates a transient confined arena for staging requests exceeding the resident cap.
    @Nullable Arena transientStagingArena(long size) {
        return size > MAX_STAGING_BYTES ? Arena.ofConfined() : null;
    }

    MemorySegment stage(long size, @Nullable Arena transientArena) {
        if (transientArena != null) {
            return transientArena.allocate(size, 16);
        }
        if (staging.byteSize() < size) {
            var next = Arena.ofConfined();
            try {
                staging = next.allocate(Math.max(65536, size), 16);
            } catch (RuntimeException | Error failure) {
                next.close();
                throw failure;
            }
            if (stagingArena != null)
                stagingArena.close();
            stagingArena = next;
        }
        return staging.asSlice(0, size);
    }

    long stagingCapacity() {
        return staging.byteSize();
    }

    @Override
    public HALCommandEncoder encoder() {
        return commands;
    }

    @Override
    public HALTexture importDXGI(long handle, int width, int height) {
        return new D3D11Texture(this, handle, width, height);
    }

    @Override
    public HALBuffer createBuffer(HALBuffer.Kind kind, int capacity) {
        return resources.track(new D3D11Buffer(this, kind, capacity));
    }

    @Override
    public HALTexture createTexture(HALTexture.Format format, int w, int h, boolean target, int samples) {
        if (samples < 0)
            throw new IllegalArgumentException("Negative sample count");
        return resources.track(new D3D11Texture(this, format, w, h, target, Math.max(1, samples)));
    }

    @Override
    public HALSurface createSurface(NativeHandleCapability handle, int width, int height) {
        resources.checkOpen();
        try {
            return resources.track(new D3D11Surface(this, handle, width, height));
        } catch (IllegalStateException hardware) {
            if (warp)
                throw hardware;
            try {
                return resources.track(new WARPSurface(this, handle, width, height));
            } catch (RuntimeException software) {
                software.addSuppressed(hardware);
                throw software;
            }
        }
    }

    boolean hasPrewarmedSolidColor() {
        return prewarmedSolidColor != null;
    }

    @Override
    public HALPipelineState createPipeline(String vertex, String fragment, HALPipelineState.Layout layout) {
        resources.checkOpen();
        String expected = layout == HALPipelineState.Layout.QUAD ? "PrismVertex" : "PhongVertex";
        if (!expected.equals(vertex))
            throw new IllegalArgumentException("Unexpected vertex shader " + vertex);
        if (layout == HALPipelineState.Layout.QUAD && "Solid_Color".equals(fragment) && prewarmedSolidColor != null) {
            var reused = prewarmedSolidColor;
            prewarmedSolidColor = null;
            return reused;
        }
        var vs = vertices.computeIfAbsent(layout, key -> new D3D11Program.Vertex(this, vertex, key));
        return resources.track(new D3D11Program(this, vs, fragment, layout));
    }

    @Override
    public void close() {
        if (closed)
            return;
        resources.checkOpen();
        closed = true;
        prewarmedSolidColor = null;
        try {
            if (commands != null)
                commands.close();
            ClearState.run(context());
            resources.close();
        } finally {
            if (stagingArena != null) {
                stagingArena.close();
                stagingArena = null;
                staging = MemorySegment.NULL;
            }
            for (var state : states.reversed())
                state.close();
            immediate.close();
            device.close();
        }
    }
}
