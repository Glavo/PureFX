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

package org.glavo.purefx.internal.prism.hal.gl;

abstract class GLResource implements AutoCloseable {
    final GLDevice device;
    final GLBindings gl;
    private boolean released;

    GLResource(GLDevice device) {
        this.device = device;
        this.gl = device.gl;
    }

    final void require(GLDevice owner) {
        device.resources.checkOpen();
        if (device != owner)
            throw new IllegalArgumentException("Foreign GL resource");
        if (released)
            throw new IllegalStateException("Released GL resource");
    }

    abstract void destroy();

    @Override
    public final void close() {
        if (released)
            return;
        device.resources.release(this);
        released = true;
        destroy();
    }
}
