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

package org.glavo.purefx.internal.iio.jpeg;

import java.io.DataInputStream;
import java.io.IOException;

/** Canonical JPEG Huffman codes, indexed by code length. */
final class HuffmanTable {
    private final int[] limit = new int[17];
    private final int[] offset = new int[17];
    private final byte[] symbols;

    HuffmanTable(DataInputStream segment) throws IOException {
        int count = 0;
        int code = 0;
        for (int length = 1; length <= 16; length++) {
            int size = segment.readUnsignedByte();
            offset[length] = count - code;
            limit[length] = code + size;
            count += size;
            // JPEG reserves the all-ones code for padding.
            if (limit[length] >= 1 << length || count > 256) {
                throw new IOException("Oversubscribed JPEG Huffman table");
            }
            code = limit[length] << 1;
        }
        if (count == 0) {
            throw new IOException("Empty JPEG Huffman table");
        }
        symbols = new byte[count];
        segment.readFully(symbols);
    }

    int decode(JPEGScan scan) throws IOException {
        int code = 0;
        for (int length = 1; length <= 16; length++) {
            code = (code << 1) | scan.bits(1);
            if (code < limit[length]) {
                return symbols[code + offset[length]] & 255;
            }
        }
        throw new IOException("Invalid JPEG Huffman code");
    }
}
