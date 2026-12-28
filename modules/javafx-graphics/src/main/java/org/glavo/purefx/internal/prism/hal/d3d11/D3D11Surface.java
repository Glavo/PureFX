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
import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;
import org.glavo.purefx.internal.prism.hal.*;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.COM.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.D3D11SwapchainDesc.*;

final class D3D11Surface extends D3D11Resource implements PureGPUSurface {
    private final COM chain;
    private final D3D11SwapchainDesc mode;
    private COM output, view;
    private int width, height;

    D3D11Surface(D3D11Device device, NativeHandleCapability window, int width, int height) {
        super(device);
        if (window.nativeSurfaceKind() != NativeSurfaceKind.WIN32_HWND || window.nativeWindowHandle() == 0) {
            throw new IllegalArgumentException("Expected a valid HWND");
        }
        validate(width, height);
        long hwnd = window.nativeWindowHandle();
        try (var arena = Arena.ofConfined()) {
            var flip = createFlip(arena, device.ptr(), hwnd, width, height);
            if (flip == null) {
                mode = DISCARD;
                try (var factory = create(CreateDXGIFactory1, mode.factoryID(arena))) {
                    chain = create(CreateSwapChain, factory.ptr(), device.ptr(),
                            mode.build(arena, width, height, hwnd, false));
                }
            } else {
                mode = flip.mode;
                chain = flip.chain;
            }
        }
        try {
            attach(width, height);
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    private record Flip(COM chain, D3D11SwapchainDesc mode) {}

    private static Flip createFlip(Arena arena, MemorySegment device, long hwnd, int width, int height) {
        var out = arena.allocate(ADDRESS);
        if (CreateDXGIFactory1.result(FLIP_DISCARD.factoryID(arena), out) < 0)
            return null;
        try (var factory = new COM(out.get(ADDRESS, 0))) {
            var window = MemorySegment.ofAddress(hwnd);
            for (var mode : new D3D11SwapchainDesc[] { FLIP_DISCARD, FLIP_SEQUENTIAL }) {
                for (int attempt = 0; attempt < 2; attempt++) {
                    var desc = mode.build(arena, width, height, hwnd, attempt != 0);
                    out.set(ADDRESS, 0, NULL);
                    int hr = CreateSwapChainForHwnd.result(factory.ptr(), device, window, desc, NULL, NULL, out);
                    if (hr >= 0)
                        return new Flip(new COM(out.get(ADDRESS, 0)), mode);
                }
            }
        }
        return null;
    }

    private void validate(int w, int h) {
        int max = device.info().maxTextureSize();
        if (w < 1 || h < 1 || w > max || h > max)
            throw new IllegalArgumentException("Invalid backbuffer size");
    }

    private void attach(int w, int h) {
        try (var arena = Arena.ofConfined()) {
            var iid = ints(arena, 0x6f15aaf2, 0x4e89d208, 0x9548b49a, 0x9c4fd335);
            output = create(GetBuffer, chain.ptr(), 0, iid);
            view = create(CreateRenderTargetView, device.ptr(), output.ptr(), NULL);
            width = w;
            height = h;
        }
    }

    @Override
    public void resize(int w, int h) {
        require(device);
        validate(w, h);
        if (view != null && width == w && height == h)
            return;
        detach();
        ResizeBuffers.check(chain.ptr(), mode.bufferCount, w, h, 87, 0);
        attach(w, h);
    }

    @Override
    public void present(PureGPUTexture source, boolean vsync, int x, int y, int width, int height) {
        require(device);
        // Flip buffers rotate after Present. Copy the complete retained Prism image on each frame.
        device.commands.present((D3D11Texture) source, output.ptr(), view.ptr(), this.width, this.height);
        Present.check(chain.ptr(), vsync ? 1 : 0, 0);
    }

    private void detach() {
        if (view != null)
            view.close();
        if (output != null)
            output.close();
        output = view = null;
        Flush.run(device.context());
    }

    @Override
    void destroy() {
        detach();
        chain.close();
        Flush.run(device.context());
    }
}
