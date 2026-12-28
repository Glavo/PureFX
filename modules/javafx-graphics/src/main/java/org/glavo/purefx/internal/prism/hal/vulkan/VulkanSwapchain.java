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
import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandCaption;

import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/// The acquisition semaphore retires with the fence. Present semaphores belong to individual images.
final class VulkanSwapchain implements PureGPUSurface {
    private static final int OUT_OF_DATE = -1000001004;
    private static final int SUBOPTIMAL = 1000001003;
    private static final int VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR = 2;
    private final VulkanDevice d;
    private final boolean wayland;
    private final Executor presenter;
    private boolean presented;
    private final int top;
    private final ArrayList<VkImage> images = new ArrayList<>();
    private long[] ready = {};
    private long surface, chain;
    private int width, height;
    private boolean stale = true;
    private boolean vsync;

    VulkanSwapchain(VulkanDevice device, NativeHandleCapability window, int width, int height) {
        d = device;
        wayland = window.nativeSurfaceKind() == NativeSurfaceKind.WAYLAND_SURFACE;
        presenter = window.presentationExecutor();
        top = window.nativeTopInset();
        surface = WSISurface.create(d, window);
        resize(width, height);
    }

    @Override
    public void resize(int width, int height) {
        d.resources.checkOpen();
        this.width = width;
        this.height = height;
        stale = true;
    }

    private int selectFormat(Arena arena) {
        var count = arena.allocate(JAVA_INT);
        d.check(d.vk.call(GET_SURFACE_FORMATS, d.physical, surface, count, 0L));
        var formats = arena.allocate(8L * count.get(JAVA_INT, 0), 4);
        d.check(d.vk.call(GET_SURFACE_FORMATS, d.physical, surface, count, formats));
        boolean rgba = false;
        for (int n = 0; n < count.get(JAVA_INT, 0); n++) {
            if (formats.get(JAVA_INT, 8L * n + 4) != 0)
                continue;
            int format = formats.get(JAVA_INT, 8L * n);
            if (format == 44 || format == 0)
                return 44;
            rgba |= format == 37;
        }
        if (rgba)
            return 37;
        throw new IllegalStateException("Surface lacks an 8-bit UNORM format");
    }

    /// Selects mailbox or immediate mode for uncapped rendering, with FIFO as fallback.
    private int presentMode(Arena arena) {
        if (vsync)
            return 2;
        var count = arena.allocate(JAVA_INT);
        d.check(d.vk.call(GET_PRESENT_MODES, d.physical, surface, count, 0L));
        var modes = arena.allocate(JAVA_INT, count.get(JAVA_INT, 0));
        d.check(d.vk.call(GET_PRESENT_MODES, d.physical, surface, count, modes));
        int best = 2;
        for (int n = 0; n < count.get(JAVA_INT, 0); n++) {
            int mode = modes.getAtIndex(JAVA_INT, n);
            if (mode == 1)
                return 1;
            if (mode == 0)
                best = 0;
        }
        return best;
    }

    private boolean recreate(int width, int height) {
        if (width <= 0 || height <= 0)
            return false;
        if (chain != 0)
            d.check(d.vk.call(DEVICE_IDLE, d.handle));
        try (var arena = Arena.ofConfined()) {
            var caps = arena.allocate(52, 4);
            d.check(d.vk.call(GET_SURFACE_CAPABILITIES, d.physical, surface, caps));
            int max = caps.get(JAVA_INT, 4);
            int desired = caps.get(JAVA_INT, 0) + 1;
            int format = selectFormat(arena);
            int supported = caps.get(JAVA_INT, 48);
            int usage = 2; // VK_IMAGE_USAGE_TRANSFER_DST_BIT
            if ((supported & usage) == 0)
                throw new UnsupportedOperationException("Swapchain cannot receive blits");
            if (caps.get(JAVA_INT, 8) != -1) {
                width = caps.get(JAVA_INT, 8);
                height = caps.get(JAVA_INT, 12);
            }
            width = Math.clamp(width, caps.get(JAVA_INT, 16), caps.get(JAVA_INT, 24));
            height = Math.clamp(height, caps.get(JAVA_INT, 20), caps.get(JAVA_INT, 28));
            if (width == 0 || height == 0)
                return false;
            var info = struct(arena, 104, 1000001000);
            put(info, 24, surface);
            i(info, 32, max == 0 ? desired : Math.min(max, desired));
            i(info, 36, format);
            i(info, 44, width);
            i(info, 48, height);
            i(info, 52, 1);
            i(info, 56, usage);
            i(info, 80, caps.get(JAVA_INT, 40));
            // Wayland composites Prism's premultiplied pixels, including popup shadows.
            int alpha = caps.get(JAVA_INT, 44);
            i(info, 84, wayland && (alpha & VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR) != 0
                    ? VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR
                    : Integer.lowestOneBit(alpha));
            i(info, 88, presentMode(arena));
            i(info, 92, 1);
            put(info, 96, chain);
            var out = arena.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_SWAPCHAIN, d.handle, info, 0L, out));
            releaseImages();
            chain = out.get(JAVA_LONG, 0);
            var count = arena.allocate(JAVA_INT);
            d.check(d.vk.call(GET_SWAPCHAIN_IMAGES, d.handle, chain, count, 0L));
            var handles = arena.allocate(JAVA_LONG, count.get(JAVA_INT, 0));
            d.check(d.vk.call(GET_SWAPCHAIN_IMAGES, d.handle, chain, count, handles));
            ready = new long[count.get(JAVA_INT, 0)];
            for (int n = 0; n < ready.length; n++) {
                images.add(new VkImage(d, width, height, format, handles.getAtIndex(JAVA_LONG, n)));
                ready[n] = semaphore(arena);
            }
            stale = false;
            return true;
        }
    }

    /// Creates an unsignaled binary semaphore.
    private long semaphore(Arena arena) {
        var out = arena.allocate(JAVA_LONG);
        d.check(d.vk.call(CREATE_SEMAPHORE, d.handle, struct(arena, 24, 9), 0L, out));
        return out.get(JAVA_LONG, 0);
    }

    @Override
    public void present(PureGPUTexture source, boolean vsync, int x, int y, int w, int h) {
        d.finishPresentation();
        var texture = (VulkanTexture) source;
        texture.require(d);
        if (surface == 0)
            throw new IllegalStateException("Closed Vulkan surface");
        if (vsync != this.vsync) {
            this.vsync = vsync;
            stale = true;
        }
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_INT);
            for (int attempt = 0; attempt < 2; attempt++) {
                if (stale && !recreate(width, height + top))
                    return;
                long acquire = d.frame.acquireSemaphore(a);
                long result = d.vk.acquireNextImageKHR(d.handle, chain, -1L, acquire, 0L, out);
                stale = result == OUT_OF_DATE || result == SUBOPTIMAL;
                if (result == OUT_OF_DATE)
                    continue;
                if (result != SUBOPTIMAL)
                    d.check(result);
                int index = out.get(JAVA_INT, 0);
                var dest = images.get(index);
                int caption = Math.min(top, dest.height - 1);
                texture.readable().copyTo(dest, 0, 0, texture.width(), texture.height(),
                        0, caption, dest.width, dest.height);
                if (caption > 0) {
                    long bytes = 4L * dest.width * caption;
                    var ring = d.frame.instances;
                    var stage = ring.reserve(bytes);
                    WaylandCaption.paint(stage.pixels.asSlice(ring.offset, bytes), dest.width, caption);
                    var region = VkImage.region(a, ring.offset, 0, 0, dest.width, caption);
                    d.vk.cmdCopyBufferToImage(d.command(), stage.handle, dest.image, 7, 1, region);
                }
                dest.transition(1000001002);
                long swapchain = chain;
                long signal = ready[index];
                d.submit(acquire, signal);
                // Present the first frame inline to resolve dispatch on the render thread and report WSI errors.
                if (presenter == null || !presented) {
                    checkPresentation(post(swapchain, signal, index));
                    presented = true;
                } else {
                    var future = CompletableFuture.supplyAsync(() -> post(swapchain, signal, index), presenter);
                    d.deferPresentation(() -> checkPresentation(future.join()));
                }
                return;
            }
        }
    }

    private int post(long swapchain, long semaphore, int index) {
        try (var a = Arena.ofConfined()) {
            var info = struct(a, 64, 1000001001);
            i(info, 16, 1);
            ptr(info, 24, a.allocateFrom(JAVA_LONG, semaphore));
            i(info, 32, 1);
            ptr(info, 40, a.allocateFrom(JAVA_LONG, swapchain));
            ptr(info, 48, a.allocateFrom(JAVA_INT, index));
            return d.vk.queuePresentKHR(d.queue, info);
        }
    }

    private void checkPresentation(int result) {
        if (result == OUT_OF_DATE || result == SUBOPTIMAL)
            stale = true;
        else
            d.check(result);
    }

    private void releaseImages() {
        images.clear();
        for (long semaphore : ready) {
            if (semaphore != 0)
                d.vk.call(DESTROY_SEMAPHORE, d.handle, semaphore, 0L);
        }
        if (chain != 0)
            d.vk.call(DESTROY_SWAPCHAIN, d.handle, chain, 0L);
        chain = 0;
        ready = new long[0];
    }

    @Override
    public void close() {
        if (surface == 0)
            return;
        d.resources.release(this);
        try {
            try {
                d.finishPresentation();
            } finally {
                if (chain != 0 && !d.isLost())
                    d.check(d.vk.call(DEVICE_IDLE, d.handle));
            }
        } finally {
            releaseImages();
            d.vk.call(DESTROY_SURFACE, d.vk.instance, surface, 0L);
            surface = 0;
        }
    }
}
