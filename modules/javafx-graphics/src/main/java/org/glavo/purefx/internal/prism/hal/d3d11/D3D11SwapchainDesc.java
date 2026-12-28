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

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// DXGI swap effects and their compatible Win32 descriptor formats.
public enum D3D11SwapchainDesc {
    /// Windows 10 flip model.
    FLIP_DISCARD(4, 2),

    /// Windows 8 flip model.
    FLIP_SEQUENTIAL(3, 2),

    /// Original windowed blit model.
    DISCARD(0, 1);

    /// Native DXGI_SWAP_EFFECT value.
    private final int effect;

    /// Number of DXGI buffers used at creation and resize.
    public final int bufferCount;

    /// Pairs an effect with a legal buffer count.
    D3D11SwapchainDesc(int effect, int bufferCount) {
        this.effect = effect;
        this.bufferCount = bufferCount;
    }

    /// Requests IDXGIFactory1 for the original swapchain or IDXGIFactory2 for flip presentation.
    public MemorySegment factoryID(Arena arena) {
        return this == DISCARD
                ? arena.allocateFrom(JAVA_INT, 0x770aae78, 0x4dbaf26f, 0x3c2529a8, 0x87b3d183)
                : arena.allocateFrom(JAVA_INT, 0x50c83a1c, 0x4c48e072, 0x3036b087, 0xd0a636fa);
    }

    /// Builds DXGI_SWAP_CHAIN_DESC1 for flip presentation, or DXGI_SWAP_CHAIN_DESC for blits.
    public MemorySegment build(Arena arena, int width, int height, long hwnd, boolean stretch) {
        if (this != DISCARD) {
            return arena.allocateFrom(JAVA_INT, width, height, 87, 0, 1, 0, 0x30, bufferCount,
                    stretch ? 0 : 1, effect, 3, 0);
        }
        int offset = ADDRESS.byteSize() == 8 ? 48 : 44;
        var desc = arena.allocate(offset + ADDRESS.byteSize() + 16, ADDRESS.byteAlignment());
        desc.set(JAVA_INT, 0, width);
        desc.set(JAVA_INT, 4, height);
        desc.set(JAVA_INT, 12, 1); // Refresh rate 0/1
        desc.set(JAVA_INT, 16, 87); // B8G8R8A8_UNORM
        desc.set(JAVA_INT, 28, 1); // Sample count
        desc.set(JAVA_INT, 36, 0x30); // SHADER_INPUT | RENDER_TARGET_OUTPUT
        desc.set(JAVA_INT, 40, bufferCount);
        desc.set(ADDRESS, offset, MemorySegment.ofAddress(hwnd));
        desc.set(JAVA_INT, offset + ADDRESS.byteSize(), 1); // Windowed
        desc.set(JAVA_INT, offset + ADDRESS.byteSize() + 4, effect);
        return desc;
    }
}
