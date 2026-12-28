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

import org.glavo.purefx.internal.prism.hal.HALBuffer;

import java.nio.ByteBuffer;

import static org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Batch.*;

final class WebGL2Buffer extends WebGL2Resource implements HALBuffer {
    private final Kind kind;
    private final int capacity;
    private byte[] data = new byte[0];
    int size;

    WebGL2Buffer(WebGL2Device device, Kind kind, int capacity) {
        super(device);
        this.kind = kind;
        this.capacity = capacity;
    }

    @Override
    public Kind kind() {
        return kind;
    }

    @Override
    public int capacity() {
        return capacity;
    }

    @Override
    void define(WebGL2Batch out) {
        out.command(BUFFER, id, kind.ordinal(), capacity);
        if (size != 0)
            write(out);
    }

    void write(WebGL2Batch out) {
        out.command(DATA, id, size);
        out.write(data, 0, size);
    }

    @Override
    public void upload(ByteBuffer source) {
        id(device);
        if (source.remaining() > capacity)
            throw new IllegalArgumentException("WebGL 2 buffer overflow");
        var out = device.batch();
        size = source.remaining();
        if (data.length < size)
            data = new byte[size];
        source.get(source.position(), data, 0, size);
        if (out != null)
            write(out);
    }
}
