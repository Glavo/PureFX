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

abstract class WebGL2Resource implements AutoCloseable {
    final WebGL2Device device;
    int id;

    WebGL2Resource(WebGL2Device device) {
        this.device = device;
    }

    final int id(WebGL2Device owner) {
        if (owner != device || id == 0)
            throw new IllegalStateException("Invalid WebGL 2 resource");
        return id;
    }

    abstract void define(WebGL2Batch out);

    @Override
    public final void close() {
        if (id != 0)
            device.release(this);
    }
}
