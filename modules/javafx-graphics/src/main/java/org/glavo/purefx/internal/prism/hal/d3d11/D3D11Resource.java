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

abstract class D3D11Resource implements AutoCloseable {
    final D3D11Device device;
    private boolean closed;

    D3D11Resource(D3D11Device device) {
        this.device = device;
        device.resources.checkOpen();
    }

    final void require(D3D11Device owner) {
        if (device != owner)
            throw new IllegalArgumentException("Foreign D3D11 resource");
        device.resources.checkOpen();
        if (closed)
            throw new IllegalStateException("Closed D3D11 resource");
    }

    abstract void destroy();

    @Override
    public final void close() {
        if (closed)
            return;
        device.resources.release(this);
        closed = true;
        destroy();
    }
}
