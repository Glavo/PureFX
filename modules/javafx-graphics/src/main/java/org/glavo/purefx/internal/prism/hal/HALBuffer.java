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

package org.glavo.purefx.internal.prism.hal;

import java.nio.ByteBuffer;

public interface HALBuffer extends AutoCloseable {
    enum Kind {
        VERTEX, INDEX, UNIFORM
    }

    Kind kind();

    int capacity();

    /// Replaces the active data with the remaining bytes, preserving the source position.
    void upload(ByteBuffer data);

    /// Uploads the remaining bytes at the given byte offset, preserving the source position.
    default void upload(ByteBuffer data, int dstOffset, boolean discard) {
        if (dstOffset != 0)
            throw new UnsupportedOperationException("Non-zero buffer upload offset unsupported");
        upload(data);
    }

    @Override
    void close();
}
