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

package org.glavo.purefx.internal.prism.sw;

import com.sun.prism.PixelFormat;
import com.sun.prism.impl.BaseResourcePool;
import com.sun.prism.impl.PrismSettings;
import com.sun.prism.impl.TextureResourcePool;

final class PureSWTexturePool extends BaseResourcePool<Object> implements TextureResourcePool<Object> {
    PureSWTexturePool() {
        this(Math.min(Runtime.getRuntime().maxMemory() / 4, PrismSettings.maxVram));
    }

    private PureSWTexturePool(long limit) {
        super(Math.min(limit / 2, PrismSettings.targetVram), limit);
    }

    @Override
    public long size(Object array) {
        return array instanceof int[] pixels ? pixels.length * 4L : ((byte[]) array).length;
    }

    @Override
    public long estimateTextureSize(int width, int height, PixelFormat format) {
        return (long) width * height * (format == PixelFormat.BYTE_ALPHA ? 1 : 4);
    }

    @Override
    public long estimateRTTextureSize(int width, int height, boolean depth) {
        return (long) width * height * 4;
    }
}
