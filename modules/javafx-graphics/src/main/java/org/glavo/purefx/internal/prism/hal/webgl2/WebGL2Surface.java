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

package org.glavo.purefx.internal.prism.hal.webgl2;

import org.glavo.purefx.internal.prism.hal.HALSurface;
import org.glavo.purefx.internal.prism.hal.HALTexture;

import static org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Batch.*;

final class WebGL2Surface extends WebGL2Resource implements HALSurface {
    private final long window;
    private int width, height;

    WebGL2Surface(WebGL2Device device, long window, int width, int height) {
        super(device);
        this.window = window;
        this.width = width;
        this.height = height;
    }

    @Override
    void define(WebGL2Batch out) {
        out.command(SURFACE, id, (int) (window >>> 32), (int) window, width, height);
    }

    @Override
    public void resize(int width, int height) {
        id(device);
        if (width < 1 || height < 1)
            throw new IllegalArgumentException("Invalid surface size");
        var out = device.batch();
        this.width = width;
        this.height = height;
        if (out != null)
            define(out);
    }

    @Override
    public void present(HALTexture source, boolean vsync, int x, int y, int width, int height) {
        var image = (WebGL2Texture) source;
        device.command(PRESENT, id(device), image.id(device));
        if (!image.presented) {
            image.presented = true;
            device.history.clear(image.id);
        }
        device.flush(true);
    }
}
