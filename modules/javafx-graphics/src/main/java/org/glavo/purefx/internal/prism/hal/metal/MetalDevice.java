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

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.*;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Map;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.prism.hal.metal.MetalCalls.*;

final class MetalDevice implements PureGPUDevice {
    final ResourceLifecycleTracker resources = new ResourceLifecycleTracker();
    final MemorySegment handle;
    final MemorySegment queue;
    final MemorySegment[] samplers = new MemorySegment[4];
    final MemorySegment depthTest, depthWrite;
    private final GPUAdapterInfo info;
    private final Map<String, MemorySegment> functions = new HashMap<>();
    private final MetalEncoder encoder;
    private boolean closed;

    MetalDevice() {
        try (var ignored = pool()) {
            handle = defaultDevice();
            if (handle.address() == 0 || cls("CAMetalLayer").address() == 0) {
                release(handle);
                throw new UnsupportedOperationException("No Metal device");
            }
            try {
                queue = own(ptr(handle, "newCommandQueue"), "command queue");
                int samples = 1;
                if (responds(handle, "supportsTextureSampleCount:") && supportsResolve()) {
                    for (long n : new long[] { 4, 2 }) {
                        if ((byte) msg("bl", handle, "supportsTextureSampleCount:", n) != 0) {
                            samples = (int) n;
                            break;
                        }
                    }
                }
                info = new GPUAdapterInfo("Apple", text(ptr(handle, "name")), "Metal", 16384, samples, false);
                for (int index = 0; index < samplers.length; index++)
                    samplers[index] = sampler(index);
                depthTest = depthState(3);
                depthWrite = depthState(7);
                encoder = new MetalEncoder(this);
                // Reject a device without a working runtime compiler before Prism installs the pipeline.
                try (var probe = new MetalPipeline(this, "PrismVertex", "Solid_Color",
                        PureGPUPipelineState.Layout.QUAD)) {
                    probe.state(80, 1, false, PureGPUPipelineState.Blend.SRC);
                }
            } catch (Throwable failure) {
                try {
                    resources.close();
                } finally {
                    release(handle);
                }
                throw failure;
            }
        }
    }

    // Store-and-resolve is available on macOS 10.12 and newer.
    static boolean supportsResolve() {
        var version = System.getProperty("os.version", "10.11").split("[.]");
        int major = Integer.parseInt(version[0]);
        return major > 10 || major == 10 && version.length > 1 && Integer.parseInt(version[1]) >= 12;
    }

    private MemorySegment own(MemorySegment value, String label) {
        require(value, label);
        resources.track(() -> release(value));
        return value;
    }

    private MemorySegment depthState(long comparison) {
        var desc = descriptor("MTLDepthStencilDescriptor");
        try {
            property(desc, "setDepthCompareFunction:", comparison);
            set(desc, "setDepthWriteEnabled:", true);
            return own(ptr(handle, "newDepthStencilStateWithDescriptor:", desc), "depth stencil state");
        } finally {
            release(desc);
        }
    }

    private MemorySegment sampler(int index) {
        var desc = descriptor("MTLSamplerDescriptor");
        try {
            property(desc, "setMinFilter:", index & 1);
            property(desc, "setMagFilter:", index & 1);
            property(desc, "setSAddressMode:", index & 2);
            property(desc, "setTAddressMode:", index & 2);
            return own(ptr(handle, "newSamplerStateWithDescriptor:", desc), "sampler");
        } finally {
            release(desc);
        }
    }

    MemorySegment function(String name, String entry) {
        return functions.computeIfAbsent(name, key -> {
            String source = key.startsWith("$") ? MetalPipeline.TRANSFER : PureShaderCatalog.get(key).source("msl");
            try (var ignored = pool(); var arena = Arena.ofConfined()) {
                var error = arena.allocate(ADDRESS);
                var library = checked(ptr(handle, "newLibraryWithSource:options:error:", str(source),
                        MemorySegment.NULL, error), error, name);
                try {
                    return own(ptr(library, "newFunctionWithName:", str(entry)), entry);
                } finally {
                    release(library);
                }
            }
        });
    }

    @Override
    public GPUAdapterInfo info() {
        return info;
    }

    @Override
    public MetalEncoder encoder() {
        return encoder;
    }

    @Override
    public PureGPUTexture createTexture(PureGPUTexture.Format format, int w, int h,
            boolean renderTarget, int samples) {
        resources.checkOpen();
        return resources.track(new MetalTexture(this, format, w, h, renderTarget, Math.max(1, samples)));
    }

    @Override
    public PureGPUBuffer createBuffer(PureGPUBuffer.Kind kind, int capacity) {
        resources.checkOpen();
        return resources.track(new MetalBuffer(this, kind, capacity));
    }

    @Override
    public PureGPUSurface createSurface(NativeHandleCapability target, int width, int height) {
        resources.checkOpen();
        return resources.track(new MetalSurface(this, target, width, height));
    }

    @Override
    public PureGPUPipelineState createPipeline(String vertex, String fragment, PureGPUPipelineState.Layout layout) {
        resources.checkOpen();
        return resources.track(new MetalPipeline(this, vertex, fragment, layout));
    }

    @Override
    public void close() {
        if (closed)
            return;
        resources.checkOpen();
        closed = true;
        try {
            encoder.sync();
        } finally {
            try {
                resources.close();
            } finally {
                release(handle);
            }
        }
    }
}
