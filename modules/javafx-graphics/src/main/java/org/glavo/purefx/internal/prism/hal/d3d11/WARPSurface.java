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
import org.glavo.purefx.internal.prism.hal.PureGPUSurface;
import org.glavo.purefx.internal.prism.hal.PureGPUTexture;

import java.nio.ByteBuffer;

/// Presentation fallback when the hardware device works offscreen but cannot create a swap chain.
final class WARPSurface extends D3D11Resource implements PureGPUSurface {
    private final D3D11Device warp = new D3D11Device(true);
    private final PureGPUSurface output;
    private PureGPUTexture image;
    private ByteBuffer pixels;

    WARPSurface(D3D11Device device, NativeHandleCapability handle, int width, int height) {
        super(device);
        try {
            output = warp.createSurface(handle, width, height);
        } catch (RuntimeException | Error failure) {
            warp.close();
            throw failure;
        }
    }

    @Override
    public void resize(int width, int height) {
        require(device);
        output.resize(width, height);
    }

    @Override
    public void present(PureGPUTexture source, boolean vsync, int x, int y, int width, int height) {
        require(device);
        int w = source.width(), h = source.height();
        if (image == null || image.width() != w || image.height() != h) {
            var buffer = ByteBuffer.allocateDirect(Math.multiplyExact(w * 4, h));
            var texture = warp.createTexture(PureGPUTexture.Format.BGRA8, w, h, false, 1);
            if (image != null)
                image.close();
            image = texture;
            pixels = buffer;
        }
        device.commands.readback(source, 0, 0, w, h, pixels, w * 4);
        image.upload(0, 0, w, h, pixels, w * 4);
        output.present(image, vsync, x, y, width, height);
    }

    @Override
    void destroy() {
        warp.close();
    }
}
