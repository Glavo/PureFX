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

import org.glavo.purefx.internal.prism.hal.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.vulkan.VkCall.*;
import static org.glavo.purefx.internal.prism.hal.vulkan.VkUtil.*;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;
import java.util.HashMap;
import static org.glavo.purefx.internal.prism.hal.PureGPUPipelineState.*;

/// Pipelines share one descriptor ABI across all generated shader variants.
final class VulkanPipelines implements AutoCloseable {
    record Pass(int format, int samples, boolean depth) {}

    private record Key(long vertex, long fragment, Layout vertexLayout, Blend blend, Cull cull, boolean depth,
            boolean wireframe, Pass pass) {}

    private final VulkanDevice d;
    private final PipelineCacheFile file;
    private final HashMap<String, Long> modules = new HashMap<>();
    private final HashMap<Pass, Long> passes = new HashMap<>();
    private final HashMap<Key, Long> pipelines = new HashMap<>();
    final long[] samplers = new long[4];
    long descriptorLayout, layout;
    private long cache;

    VulkanPipelines(VulkanDevice device) {
        d = device;
        file = new PipelineCacheFile(d.properties);
        try (var a = Arena.ofConfined()) {
            cache = createCache(a, file.read());
            var bindings = a.allocate(24 * 10, 8);
            for (int n = 0; n < 10; n++) {
                i(bindings, n * 24, n);
                i(bindings, n * 24 + 4, n < 2 ? 6 : (n & 1) == 0 ? 2 : 0);
                i(bindings, n * 24 + 8, 1);
                i(bindings, n * 24 + 12, n == 0 ? 1 : 16);
            }
            var setInfo = struct(a, 32, 32);
            i(setInfo, 20, 10);
            ptr(setInfo, 24, bindings);
            descriptorLayout = create(a, CREATE_DESCRIPTOR_SET_LAYOUT, setInfo);
            var pipelineInfo = struct(a, 48, 30);
            i(pipelineInfo, 20, 1);
            ptr(pipelineInfo, 24, a.allocateFrom(JAVA_LONG, descriptorLayout));
            layout = create(a, CREATE_PIPELINE_LAYOUT, pipelineInfo);
            for (int index = 0; index < samplers.length; index++) {
                var sampler = struct(a, 80, 31);
                i(sampler, 20, index & 1);
                i(sampler, 24, index & 1);
                for (int offset = 32; offset <= 40; offset += 4)
                    i(sampler, offset, (index & 2) == 0 ? 2 : 0);
                samplers[index] = create(a, CREATE_SAMPLER, sampler);
            }
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    long module(String name) {
        return modules.computeIfAbsent(name, key -> {
            var bytes = PureShaderCatalog.get(key).bytes("spv");
            try (var a = Arena.ofConfined()) {
                var info = struct(a, 40, 16);
                put(info, 24, bytes.length);
                ptr(info, 32, a.allocate(bytes.length, 4).copyFrom(MemorySegment.ofArray(bytes)));
                return create(a, CREATE_SHADER_MODULE, info);
            }
        });
    }

    private long create(Arena a, VkCall call, MemorySegment info) {
        var out = a.allocate(JAVA_LONG);
        d.check(d.vk.call(call, d.handle, info, 0L, out));
        return out.get(JAVA_LONG, 0);
    }

    /// Retries with no initial data if the driver rejects the serialized cache.
    private long createCache(Arena a, byte[] bytes) {
        var info = struct(a, 40, 17);
        if (bytes.length != 0) {
            put(info, 24, bytes.length);
            ptr(info, 32, a.allocate(bytes.length, 8).copyFrom(MemorySegment.ofArray(bytes)));
            var out = a.allocate(JAVA_LONG);
            long result = d.vk.call(CREATE_PIPELINE_CACHE, d.handle, info, 0L, out);
            if (result == 0)
                return out.get(JAVA_LONG, 0);
            if (result == -4)
                d.check(result);
            put(info, 24, 0);
            put(info, 32, 0);
        }
        return create(a, CREATE_PIPELINE_CACHE, info);
    }

    /// Exports a complete cache when the device supports it.
    void saveCache() {
        if (!file.enabled() || cache == 0 || d.isLost())
            return;
        try (var a = Arena.ofConfined()) {
            var size = a.allocate(JAVA_LONG);
            long result = d.vk.call(GET_PIPELINE_CACHE_DATA, d.handle, cache, size, 0L);
            if (result == -4)
                d.check(result);
            long length = size.get(JAVA_LONG, 0);
            if (result != 0 || length < 32 || length > PipelineCacheFile.LIMIT - 4)
                return;
            var bytes = a.allocate(length, 8);
            result = d.vk.call(GET_PIPELINE_CACHE_DATA, d.handle, cache, size, bytes);
            if (result == -4)
                d.check(result);
            if (result != 0)
                return;
            // The first query gives an upper bound. Some drivers return less than a complete header.
            long exportedCacheBytes = size.get(JAVA_LONG, 0);
            if (exportedCacheBytes < 32 || exportedCacheBytes > length)
                return;
            file.save(bytes.asSlice(0, exportedCacheBytes));
        }
    }

    long pass(Pass pass) {
        return passes.computeIfAbsent(pass, key -> {
            try (var a = Arena.ofConfined()) {
                var attachments = a.allocateFrom(JAVA_INT,
                        0, key.format(), key.samples(), 0, 0, 2, 1, 2, 2,
                        0, d.depthFormat, key.samples(), 0, 0, 2, 1, 3, 3);
                var subpass = a.allocate(72, 8);
                i(subpass, 24, 1);
                ptr(subpass, 32, a.allocateFrom(JAVA_INT, 0, 2));
                if (key.depth())
                    ptr(subpass, 48, a.allocateFrom(JAVA_INT, 1, 3));
                var info = struct(a, 64, 38);
                i(info, 20, key.depth() ? 2 : 1);
                ptr(info, 24, attachments);
                i(info, 32, 1);
                ptr(info, 40, subpass);
                return create(a, CREATE_RENDER_PASS, info);
            }
        });
    }

    long pipeline(VulkanProgram program, Pass pass, Blend blend, Cull cull, boolean depth, boolean wireframe) {
        return pipelines.computeIfAbsent(new Key(program.vertex, program.fragment, program.layout(),
                blend, cull, depth, wireframe, pass), this::createPipeline);
    }

    private long createPipeline(Key key) {
        try (var a = Arena.ofConfined()) {
            var stages = a.allocate(96, 8);
            stage(a, stages, key.vertex(), 1, "vertexMain");
            stage(a, stages.asSlice(48), key.fragment(), 16, "fragmentMain");
            var assembly = struct(a, 32, 20);
            i(assembly, 20, 3);
            var viewport = struct(a, 48, 22);
            i(viewport, 20, 1);
            i(viewport, 32, 1);
            var raster = struct(a, 64, 23);
            i(raster, 28, key.wireframe() && d.wireframe ? 1 : 0);
            i(raster, 32, switch (key.cull()) {
                case NONE -> 0;
                case FRONT -> 1;
                case BACK -> 2;
            });
            f(raster, 56, 1f);
            var multisample = struct(a, 48, 24);
            i(multisample, 20, key.pass().samples());
            var depth = struct(a, 104, 25);
            i(depth, 20, key.depth() ? 1 : 0);
            i(depth, 24, key.depth() ? 1 : 0);
            i(depth, 28, 3);
            var dynamic = struct(a, 32, 27);
            i(dynamic, 20, 2);
            ptr(dynamic, 24, a.allocateFrom(JAVA_INT, 0, 1));
            var info = struct(a, 144, 28);
            i(info, 20, 2);
            ptr(info, 24, stages);
            ptr(info, 32, vertexInput(a, key.vertexLayout()));
            ptr(info, 40, assembly);
            ptr(info, 56, viewport);
            ptr(info, 64, raster);
            ptr(info, 72, multisample);
            ptr(info, 80, depth);
            ptr(info, 88, blend(a, key.blend()));
            ptr(info, 96, dynamic);
            put(info, 104, layout);
            put(info, 112, pass(key.pass()));
            i(info, 136, -1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_GRAPHICS_PIPELINES, d.handle, cache, 1, info, 0L, out));
            return out.get(JAVA_LONG, 0);
        }
    }

    private static void stage(Arena a, MemorySegment stage, long module, int mask, String entry) {
        i(stage, 0, 18);
        i(stage, 20, mask);
        put(stage, 24, module);
        ptr(stage, 32, a.allocateFrom(entry));
    }

    private static MemorySegment vertexInput(Arena a, Layout layout) {
        boolean mesh = layout == Layout.MESH;
        var attributes = mesh
                ? a.allocateFrom(JAVA_INT, 0, 0, 106, 0, 1, 0, 103, 12, 2, 0, 109, 20)
                : a.allocateFrom(JAVA_INT, 0, 0, 106, 0, 1, 0, 37, 12, 2, 0, 103, 16, 3, 0, 103, 24);
        var info = struct(a, 48, 19);
        i(info, 20, 1);
        ptr(info, 24, a.allocateFrom(JAVA_INT, 0, mesh ? 36 : 32, 0));
        i(info, 32, mesh ? 3 : 4);
        ptr(info, 40, attributes);
        return info;
    }

    private static MemorySegment blend(Arena a, Blend mode) {
        int src = 1, dst = 7;
        switch (mode) {
            case SRC -> dst = 0;
            case CLEAR -> {
                src = 0;
                dst = 0;
            }
            case SRC_IN -> {
                src = 8;
                dst = 0;
            }
            case DST_IN -> {
                src = 0;
                dst = 6;
            }
            case DST_OUT -> src = 0;
            case ADD -> dst = 1;
            case SRC_OVER -> {
            }
        }
        var attachment = a.allocateFrom(JAVA_INT, 1, src, dst, 0, src, dst, 0, 15);
        var info = struct(a, 56, 26);
        i(info, 28, 1);
        ptr(info, 32, attachment);
        return info;
    }

    private void release(VkCall call, long handle) {
        if (handle != 0)
            d.vk.call(call, d.handle, handle, 0L);
    }

    private void destroy() {
        pipelines.values().forEach(h -> release(DESTROY_PIPELINE, h));
        modules.values().forEach(h -> release(DESTROY_SHADER_MODULE, h));
        passes.values().forEach(h -> release(DESTROY_RENDER_PASS, h));
        for (long sampler : samplers)
            release(DESTROY_SAMPLER, sampler);
        release(DESTROY_PIPELINE_LAYOUT, layout);
        release(DESTROY_DESCRIPTOR_SET_LAYOUT, descriptorLayout);
        release(DESTROY_PIPELINE_CACHE, cache);
    }

    @Override
    public void close() {
        try {
            saveCache();
        } finally {
            destroy();
        }
    }
}
