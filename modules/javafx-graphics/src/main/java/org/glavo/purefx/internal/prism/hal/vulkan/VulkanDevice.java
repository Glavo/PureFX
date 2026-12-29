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

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;
import org.glavo.purefx.internal.glass.xdg.internal.XDGConnection;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;

/// One graphics queue. A fence owns all resources referenced by a pending command buffer.
final class VulkanDevice implements HALDevice {
    final ResourceLifecycleTracker resources = new ResourceLifecycleTracker();
    final VkLoader vk;
    final long physical, handle, queue;
    final int family, uniformAlignment, depthFormat;
    private final int sampleCounts;
    final MemorySegment properties;
    final boolean wireframe;
    final VulkanPipelines pipelines;
    // Alternate between two slots so recording can overlap the last submission.
    VulkanFrameSlot frame;
    private VulkanFrameSlot previous;
    final VulkanEncoder encoder;
    private final MemorySegment memory;
    private final GPUAdapterInfo info;
    private XDGConnection display;
    private boolean recording, lost, closed;
    private VulkanTexture attachment;
    private boolean depthAttachment;
    long serial;

    VulkanDevice(VkLoader loader, VkLoader.Adapter adapter) {
        vk = loader;
        family = adapter.family();
        physical = adapter.physical();
        properties = adapter.properties();
        var a = vk.arena;
        memory = a.allocate(1024, 8);
        vk.call(MEMORY_PROPERTIES, physical, memory);
        uniformAlignment = Math.max(16, Math.toIntExact(properties.get(JAVA_LONG, 616)));
        var features = a.allocate(256, 4);
        vk.call(FEATURES, physical, features);
        wireframe = features.get(JAVA_INT, 52) != 0;
        features.fill((byte) 0);
        if (wireframe)
            i(features, 52, 1);
        var familyInfo = struct(a, 40, 2);
        i(familyInfo, 20, family);
        i(familyInfo, 24, 1);
        ptr(familyInfo, 32, a.allocateFrom(JAVA_FLOAT, 1f));
        var create = struct(a, 72, 3);
        i(create, 20, 1);
        ptr(create, 24, familyInfo);
        vk.strings(create, 48, java.util.List.of("VK_KHR_swapchain"));
        ptr(create, 64, features);
        var out = a.allocate(JAVA_LONG);
        check(vk.call(CREATE_DEVICE, physical, create, 0L, out));
        handle = vk.device = out.get(JAVA_LONG, 0);
        vk.call(GET_QUEUE, handle, family, 0, out);
        queue = out.get(JAVA_LONG, 0);

        depthFormat = sampleMask(129, 0x22) != 0 ? 129 : 130;
        sampleCounts = sampleMask(depthFormat, 0x22) & sampleMask(44, 0x13) & 7;
        if ((sampleCounts & 1) == 0)
            throw new UnsupportedOperationException("Missing Vulkan color or depth attachment");
        int version = properties.get(JAVA_INT, 0);
        info = new GPUAdapterInfo("0x" + Integer.toHexString(properties.get(JAVA_INT, 8)), properties.getString(20),
                (version >>> 22) + "." + ((version >>> 12) & 1023) + "." + (version & 4095),
                properties.get(JAVA_INT, 300), Integer.highestOneBit(sampleCounts), false);
        pipelines = new VulkanPipelines(this);
        try {
            frame = new VulkanFrameSlot(this);
            previous = new VulkanFrameSlot(this);
        } catch (RuntimeException | Error failure) {
            if (frame != null)
                frame.close();
            pipelines.close();
            throw failure;
        }
        encoder = new VulkanEncoder(this);
    }

    private int sampleMask(int format, int usage) {
        var out = vk.arena.allocate(32, 8);
        long result = vk.call(IMAGE_FORMAT_PROPERTIES, physical, format, 1, 0, usage, 0, out);
        return result == 0 ? out.get(JAVA_INT, 20) : 0;
    }

    int memoryType(int bits, int flags) {
        for (int k = 0; k < memory.get(JAVA_INT, 0); k++) {
            if ((bits & (1 << k)) != 0 && (memory.get(JAVA_INT, 4 + 8L * k) & flags) == flags)
                return k;
        }
        if (flags == 1)
            return memoryType(bits, 0);
        throw new UnsupportedOperationException("No compatible Vulkan memory type");
    }

    void check(long result) {
        if (result == -4)
            lost = true;
        VkLoader.success(result);
    }

    boolean isLost() {
        return lost;
    }

    long command() {
        resources.checkOpen();
        if (lost)
            throw new IllegalStateException("Vulkan device lost");
        if (!recording) {
            frame.begin();
            recording = true;
        }
        return frame.cmd;
    }

    // Keep compatible clears and draws in one pass, including across shader changes.
    void beginPass(VulkanTexture target, boolean depth, Arena arena) {
        if (attachment == target && depthAttachment == depth)
            return;
        endPass();
        target.begin(depth, arena);
        attachment = target;
        depthAttachment = depth;
    }

    void endPass() {
        if (attachment != null) {
            vk.cmdEndRenderPass(frame.cmd);
            attachment = null;
            if (encoder != null)
                encoder.resetRecordedState();
        }
    }

    void dispose(Runnable release) {
        if (recording)
            frame.defer(release::run);
        else if (previous.isPending())
            previous.defer(release::run);
        else
            release.run();
    }

    // Only the render thread changes device state. A worker may own the queue until the next submit.
    private Runnable pendingPresentation;

    void deferPresentation(Runnable completion) {
        assert pendingPresentation == null;
        pendingPresentation = completion;
    }

    void finishPresentation() {
        var completion = pendingPresentation;
        if (completion != null) {
            pendingPresentation = null;
            completion.run();
        }
    }

    void submit(long wait, long signal) {
        finishPresentation();
        if (!recording)
            return;
        // Some drivers serialize image view destruction with unrelated work on the queue.
        previous.retireIfReady();
        try (var a = Arena.ofConfined()) {
            endPass();
            check(vk.endCommandBuffer(frame.cmd));
            var submit = struct(a, 72, 4);
            if (wait != 0) {
                i(submit, 16, 1);
                ptr(submit, 24, a.allocateFrom(JAVA_LONG, wait));
                ptr(submit, 32, a.allocateFrom(JAVA_INT, 0x1000)); // Transfer stage.
                i(submit, 56, 1);
                ptr(submit, 64, a.allocateFrom(JAVA_LONG, signal));
            }
            i(submit, 40, 1);
            ptr(submit, 48, a.allocateFrom(JAVA_LONG, frame.cmd));
            recording = false;
            check(vk.queueSubmit(queue, 1, submit, frame.fence));
            frame.submitted();
            var next = previous;
            previous = frame;
            frame = next;
            serial++;
        }
    }

    void sync() {
        submit(0, 0);
        frame.await();
        previous.await();
    }

    long maxResidentRingBytes() {
        return Math.max(frame.instances.residentCapacity(), previous.instances.residentCapacity());
    }

    @Override
    public GPUAdapterInfo info() {
        return info;
    }

    @Override
    public HALTexture createTexture(HALTexture.Format format, int w, int h, boolean target, int samples) {
        resources.checkOpen();
        if (w <= 0 || h <= 0 || Math.max(w, h) > info.maxTextureSize()
                || samples > info.maxSamples() || samples < 0 || Integer.bitCount(samples) > 1
                || samples > 1 && (!target || (sampleCounts & samples) == 0))
            throw new IllegalArgumentException("Invalid Vulkan image");
        return resources.track(new VulkanTexture(this, format, w, h, target, Math.max(1, samples)));
    }

    @Override
    public HALBuffer createBuffer(HALBuffer.Kind kind, int capacity) {
        resources.checkOpen();
        return resources.track(new VulkanBuffer(this, kind, capacity));
    }

    @Override
    public HALSurface createSurface(NativeHandleCapability target, int width, int height) {
        resources.checkOpen();
        var kind = target.nativeSurfaceKind();
        if (kind == NativeSurfaceKind.WAYLAND_SURFACE || kind == NativeSurfaceKind.XCB_WINDOW) {
            // Glass may shut down while swapchain disposal is queued on the render thread.
            if (display == null)
                display = XDGConnection.acquire(kind, true);
            if (display.nativeDisplayHandle() != target.nativeDisplayHandle()) {
                throw new IllegalStateException("Vulkan surface belongs to a different display");
            }
        }
        return resources.track(new VulkanSwapchain(this, target, width, height));
    }

    @Override
    public HALPipelineState createPipeline(String vertex, String fragment, HALPipelineState.Layout layout) {
        resources.checkOpen();
        var shader = PureShaderCatalog.get(fragment);
        return resources.track(new VulkanProgram(this, layout, pipelines.module(vertex), pipelines.module(fragment),
                shader.samplers(), shader.byteSize()));
    }

    @Override
    public HALCommandEncoder encoder() {
        return encoder;
    }

    @Override
    public void close() {
        if (closed)
            return;
        resources.checkOpen();
        closed = true;
        try (var lease = display; vk; pipelines; var first = frame; var second = previous; resources) {
            try {
                finishPresentation();
                if (!lost)
                    submit(0, 0);
            } finally {
                if (!lost)
                    check(vk.call(DEVICE_IDLE, handle));
            }
        }
    }
}
