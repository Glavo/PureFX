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

/// Per-stream Huffman trees, block switches and recent distances.
@NotNullByDefault
final class State {
    final BitReader br;
    final int[] blockTypeTrees = new int[3 * Huffman.HUFFMAN_MAX_TABLE_SIZE];
    final int[] blockLenTrees = new int[3 * Huffman.HUFFMAN_MAX_TABLE_SIZE];

    // Current meta-block header information.
    int metaBlockLength;
    boolean inputEnd;
    boolean isUncompressed;
    boolean isMetadata;

    final HuffmanTreeGroup hGroup0 = new HuffmanTreeGroup();
    final HuffmanTreeGroup hGroup1 = new HuffmanTreeGroup();
    final HuffmanTreeGroup hGroup2 = new HuffmanTreeGroup();
    final int[] blockLength = new int[3];
    final int[] numBlockTypes = new int[3];
    final int[] blockTypeRb = new int[6];
    final int[] distRb = { 16, 15, 11, 4 };
    int distRbIdx;
    byte[] contextModes = new byte[0];
    byte[] contextMap = new byte[0];
    int contextMapSlice;
    int distContextMapSlice;
    int contextLookupOffset1;
    int contextLookupOffset2;
    int treeCommandOffset;
    byte[] distContextMap = new byte[0];
    int numDirectDistanceCodes;
    int distancePostfixMask;
    int distancePostfixBits;
    final int maxBackwardDistance;

    State(byte[] input) {
        br = new BitReader(input);
        int bits = decodeWindowBits(br);
        if (bits == 9)
            throw new BrotliRuntimeException("Reserved window size");
        maxBackwardDistance = (1 << bits) - 16;
    }

    private static int decodeWindowBits(BitReader br) {
        if (BitReader.readBits(br, 1) == 0) {
            return 16;
        }
        int n = BitReader.readBits(br, 3);
        if (n != 0) {
            return 17 + n;
        }
        n = BitReader.readBits(br, 3);
        if (n != 0) {
            return 8 + n;
        }
        return 17;
    }

}
