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

/* Copyright 2015 Google Inc. All Rights Reserved.

      Distributed under MIT license.
      See META-INF/legal/BROTLI-LICENSE.txt.
*/

package org.glavo.purefx.internal.font.internal.brotli;

import org.jetbrains.annotations.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/// Prefix lookup allows zero-padded lookahead. Every consumed bit must be present.
@NotNullByDefault
final class BitReader {
    private final ByteBuffer input;
    private int offset;
    private int bit;

    BitReader(byte[] data) {
        input = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
    }

    int peek() {
        int left = input.limit() - offset;
        if (left >= 4)
            return input.getInt(offset) >>> bit;
        int value = 0;
        for (int i = left - 1; i >= 0; i--)
            value = (value << 8) | (input.get(offset + i) & 255);
        return value >>> bit;
    }

    void advance(int count) {
        bit += count;
        offset += bit >>> 3;
        bit &= 7;
        if (offset > input.limit() || (offset == input.limit() && bit != 0))
            throw new BrotliRuntimeException("Truncated bits");
    }

    static int readBits(BitReader br, int n) {
        if (n == 0)
            return 0;
        int value = br.peek() & ((1 << n) - 1);
        br.advance(n);
        return value;
    }

    void align() {
        if (bit != 0 && readBits(this, 8 - bit) != 0)
            throw new BrotliRuntimeException("Invalid padding");
    }

    void skip(int count) {
        if (count > input.limit() - offset)
            throw new BrotliRuntimeException("Truncated block");
        offset += count;
    }

    void copy(byte[] output, int pos, int count) {
        skip(count);
        input.get(offset - count, output, pos, count);
    }

    boolean finished() {
        return offset == input.limit();
    }
}
