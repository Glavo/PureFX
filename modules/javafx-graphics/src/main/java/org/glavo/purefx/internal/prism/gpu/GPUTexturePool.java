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

package org.glavo.purefx.internal.prism.gpu;

import com.sun.prism.PixelFormat;
import com.sun.prism.impl.BaseResourcePool;
import com.sun.prism.impl.PrismSettings;
import com.sun.prism.impl.TextureResourcePool;
import org.glavo.purefx.internal.prism.hal.HALTexture;

final class GPUTexturePool extends BaseResourcePool<GPUTexturePool.Allocation>
        implements TextureResourcePool<GPUTexturePool.Allocation> {
    record Allocation(HALTexture texture, long bytes) {}

    private final int maskBytesPerPixel;

    GPUTexturePool(int maskBytesPerPixel) {
        super(PrismSettings.targetVram, PrismSettings.maxVram);
        this.maskBytesPerPixel = maskBytesPerPixel;
    }

    @Override
    public long size(Allocation data) {
        return data.bytes;
    }

    @Override
    public long estimateTextureSize(int w, int h, PixelFormat format) {
        return (long) w * h * switch (format) {
            case BYTE_ALPHA -> maskBytesPerPixel;
            case FLOAT_XYZW -> 16;
            default -> 4;
        };
    }

    @Override
    public long estimateRTTextureSize(int w, int h, boolean depth) {
        return (long) w * h * (depth ? 8 : 4);
    }
}
