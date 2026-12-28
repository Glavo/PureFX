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

package org.glavo.purefx.internal.font.internal;

import org.glavo.purefx.internal.font.internal.brotli.Decode;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.font.CorruptFontException;

/// Decodes exactly one bounded web-font stream.
@NotNullByDefault
public final class BrotliDecoder {
    private BrotliDecoder() {}

    /// Rejects both underflow and overflow of the declared table payload.
    public static byte[] decode(byte[] data, int size) {
        if (size < 0 || size > SFNT.LIMIT)
            throw new CorruptFontException("Invalid Brotli size");
        try {
            return Decode.decompress(data, size);
        } catch (RuntimeException malformed) {
            throw new CorruptFontException("Invalid Brotli stream: " + malformed.getMessage());
        }
    }
}
