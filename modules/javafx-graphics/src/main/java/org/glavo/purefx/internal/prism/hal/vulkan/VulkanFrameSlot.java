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

import java.lang.foreign.*;

import java.util.ArrayList;

import static org.glavo.purefx.internal.prism.hal.vulkan.VkCall.*;
import static org.glavo.purefx.internal.prism.hal.vulkan.VkUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Fence-owned commands and upload storage, reused only after retirement.
final class VulkanFrameSlot implements AutoCloseable {
    /// Maximum draw count in one descriptor pool.
    private static final int SETS = 256;

    /// Maximum resident upload ring capacity before falling back to deferred transient buffers.
    static final long MAX_RESIDENT_RING_BYTES = 512L << 10;

    /// Owner.
    private final VulkanDevice d;

    /// Per-slot command allocator.
    private long pool;

    /// Primary recording buffer.
    final long cmd;

    /// Completion signal for this slot.
    long fence;
    private long acquire;
    private boolean pending;

    /// Descriptor pools retained at the high-water mark.
    private final ArrayList<Long> pools = new ArrayList<>();

    /// Persistent scratch structs avoiding per-draw and per-wait native allocations.
    private final Arena scratchArena = Arena.ofAuto();
    private final MemorySegment signalSeg = scratchArena.allocate(JAVA_LONG);
    private final MemorySegment descriptorOut = scratchArena.allocate(JAVA_LONG);
    private final MemorySegment descriptorLayoutPtr = scratchArena.allocate(JAVA_LONG);
    private final MemorySegment descriptorAlloc = struct(scratchArena, 40, 34);

    /// Draw sets consumed in this recording.
    private int draws;

    /// Resources still in use by the submitted commands.
    private final ArrayList<AutoCloseable> deferred = new ArrayList<>();

    /// Dynamic uniform storage.
    final Ring uniforms;

    /// Vertex input storage.
    final Ring instances;

    /// Creates the primary command buffer and its fence.
    VulkanFrameSlot(VulkanDevice d) {
        this.d = d;
        uniforms = new Ring(16, d.uniformAlignment);
        instances = new Ring(128 | 64 | 1, 16); // Vertex, index and upload data.
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_LONG);
            var info = struct(a, 24, 39);
            i(info, 20, d.family);
            d.check(d.vk.call(CREATE_COMMAND_POOL, d.handle, info, 0L, out));
            pool = out.get(JAVA_LONG, 0);
            var alloc = struct(a, 32, 40);
            put(alloc, 16, pool);
            i(alloc, 28, 1);
            d.check(d.vk.call(ALLOCATE_COMMAND_BUFFERS, d.handle, alloc, out));
            cmd = out.get(JAVA_LONG, 0);
            d.check(d.vk.call(CREATE_FENCE, d.handle, struct(a, 24, 8), 0L, out));
            fence = out.get(JAVA_LONG, 0);
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        }
    }

    /// The submit fence also covers consumption of the acquire semaphore.
    long acquireSemaphore(Arena arena) {
        await();
        if (acquire == 0) {
            var out = arena.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_SEMAPHORE, d.handle, struct(arena, 24, 9), 0L, out));
            acquire = out.get(JAVA_LONG, 0);
        }
        return acquire;
    }

    void submitted() {
        pending = true;
    }

    boolean isPending() {
        return pending;
    }

    void retireIfReady() {
        if (!deferred.isEmpty())
            await(0L);
    }

    void await() {
        await(-1L);
    }

    private void await(long timeout) {
        if (!pending)
            return;
        signalSeg.set(JAVA_LONG, 0, fence);
        long status = d.vk.waitForFences(d.handle, 1, signalSeg, 1, timeout);
        if (timeout == 0 && status == 2)
            return; // VK_TIMEOUT
        d.check(status);
        d.check(d.vk.resetFences(d.handle, 1, signalSeg));
        pending = false;
        retire();
    }

    /// Starts a new one-time submission after retirement.
    void begin() {
        await();
        d.check(d.vk.call(RESET_COMMAND_POOL, d.handle, pool, 0));
        for (long p : pools)
            d.check(d.vk.call(RESET_DESCRIPTOR_POOL, d.handle, p, 0));
        draws = 0;
        uniforms.cursor = instances.cursor = 0;
        try (var a = Arena.ofConfined()) {
            var info = struct(a, 32, 42);
            i(info, 16, 1);
            d.check(d.vk.beginCommandBuffer(cmd, info));
        }
    }

    /// Allocates a fresh set, retaining all earlier pools until the fence signals.
    long descriptor() {
        int index = draws / SETS;
        if (index == pools.size()) {
            try (var a = Arena.ofConfined()) {
                var sizes = a.allocateFrom(JAVA_INT, 6, 2 * SETS, 2, 4 * SETS, 0, 4 * SETS);
                var info = struct(a, 40, 33);
                i(info, 20, SETS);
                i(info, 24, 3);
                ptr(info, 32, sizes);
                d.check(d.vk.call(CREATE_DESCRIPTOR_POOL, d.handle, info, 0L, descriptorOut));
                pools.add(descriptorOut.get(JAVA_LONG, 0));
            }
        }
        put(descriptorAlloc, 16, pools.get(index));
        i(descriptorAlloc, 24, 1);
        descriptorLayoutPtr.set(JAVA_LONG, 0, d.pipelines.descriptorLayout);
        ptr(descriptorAlloc, 32, descriptorLayoutPtr);
        d.check(d.vk.allocateDescriptorSets(d.handle, descriptorAlloc, descriptorOut));
        draws++;
        return descriptorOut.get(JAVA_LONG, 0);
    }

    /// Keeps a resource alive through the current submission.
    void defer(AutoCloseable resource) {
        deferred.add(resource);
    }

    /// Releases transient resources after completion or cancellation.
    private void retire() {
        RuntimeException failure = null;
        while (!deferred.isEmpty()) {
            try {
                deferred.removeLast().close();
            } catch (Exception e) {
                if (failure == null)
                    failure = new IllegalStateException("Failed to retire frame", e);
                else
                    failure.addSuppressed(e);
            }
        }
        if (failure != null)
            throw failure;
    }

    /// Destroys idle command and descriptor storage.
    @Override
    public void close() {
        if (pool != 0)
            d.vk.call(DESTROY_COMMAND_POOL, d.handle, pool, 0L);
        if (fence != 0)
            d.vk.call(DESTROY_FENCE, d.handle, fence, 0L);
        if (acquire != 0)
            d.vk.call(DESTROY_SEMAPHORE, d.handle, acquire, 0L);
        pool = fence = acquire = 0;
        for (long p : pools)
            d.vk.call(DESTROY_DESCRIPTOR_POOL, d.handle, p, 0L);
        pools.clear();
        instances.close();
        uniforms.close();
        retire();
    }

    /// Aligned bump allocator. Growth never invalidates a recorded buffer binding.
    final class Ring implements AutoCloseable {
        /// Native usage mask.
        private final int usage;

        /// Required slice alignment.
        private final int alignment;

        /// Current storage, allocated lazily.
        private MappedBuffer buffer;

        /// End of the last slice.
        private long cursor;

        /// Byte offset of the current slice.
        long offset;

        /// Configures allocation policy.
        Ring(int usage, int alignment) {
            this.usage = usage;
            this.alignment = alignment;
        }

        /// Returns storage with an exclusive range at offset.
        MappedBuffer reserve(long bytes) {
            if (bytes > MAX_RESIDENT_RING_BYTES) {
                var transientBuffer = new MappedBuffer(d, bytes, usage);
                defer(transientBuffer);
                offset = 0;
                return transientBuffer;
            }
            long nextOffset = (cursor + alignment - 1) & -(long) alignment;
            if (buffer == null || nextOffset + bytes > buffer.pixels.byteSize() || nextOffset > Integer.MAX_VALUE) {
                long capacity = buffer == null ? 65536 : Math.min(MAX_RESIDENT_RING_BYTES, buffer.pixels.byteSize() * 2);
                var next = new MappedBuffer(d, Math.max(capacity, bytes), usage);
                if (buffer != null)
                    defer(buffer);
                buffer = next;
                nextOffset = 0;
            }
            offset = nextOffset;
            cursor = nextOffset + bytes;
            return buffer;
        }

        /// Capacity of the currently retained ring buffer, or zero before first use.
        long residentCapacity() {
            return buffer == null ? 0L : buffer.pixels.byteSize();
        }

        /// Releases the retained allocation.
        @Override
        public void close() {
            if (buffer != null)
                buffer.close();
            buffer = null;
        }
    }
}
