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
import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;
import org.glavo.purefx.internal.prism.hal.PureGPUSurface;
import org.glavo.purefx.internal.prism.hal.PureGPUTexture;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.prism.hal.metal.MetalCalls.*;

/// A child CAMetalLayer keeps AppKit's backing layer owned by Glass.
final class MetalSurface extends MetalResource implements PureGPUSurface {
    private final MemorySegment layer;
    private final boolean canControlVSync;

    MetalSurface(MetalDevice device, NativeHandleCapability target, int w, int h) {
        super(device);
        if (target.nativeSurfaceKind() != NativeSurfaceKind.MACOS_CALAYER || target.nativeHandle() == 0)
            throw new IllegalArgumentException("Missing Glass backing layer");
        var backing = MemorySegment.ofAddress(target.nativeHandle());
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            layer = descriptor("CAMetalLayer");
            try {
                send(layer, "setDevice:", device.handle);
                property(layer, "setPixelFormat:", 80);
                set(layer, "setFramebufferOnly:", true);
                canControlVSync = responds(layer, "setDisplaySyncEnabled:");
                msg("vd", layer, "setContentsScale:", (double) msg("d", backing, "contentsScale"));
                msg("vR", layer, "setFrame:", msg("R", backing, "bounds", arena));
                property(layer, "setAutoresizingMask:", 2 | 16);
                resize(w, h);
                send(backing, "addSublayer:", layer);
            } catch (Throwable failure) {
                release(layer);
                throw failure;
            }
        }
    }

    @Override
    public void resize(int w, int h) {
        check(device);
        if (w <= 0 || h <= 0)
            throw new IllegalArgumentException("Invalid drawable extent");
        try (var ignored = pool(); var arena = Arena.ofConfined()) {
            msg("vP", layer, "setDrawableSize:", arena.allocateFrom(JAVA_DOUBLE, w, h));
        }
    }

    @Override
    public void present(PureGPUTexture source, boolean vsync, int x, int y, int width, int height) {
        check(device);
        try (var ignored = pool()) {
            if (canControlVSync)
                set(layer, "setDisplaySyncEnabled:", vsync);
            device.encoder().present((MetalTexture) source, ptr(layer, "nextDrawable"));
            send(cls("CATransaction"), "flush");
        }
    }

    @Override
    void destroy() {
        try (var ignored = pool()) {
            send(layer, "removeFromSuperlayer");
            release(layer);
            send(cls("CATransaction"), "flush");
        }
    }
}
