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

/// Contains a collection of huffman trees with the same alphabet size.
@NotNullByDefault
final class HuffmanTreeGroup {

    /// The maximal alphabet size in this group.
    private int alphabetSize;

    /// Storage for Huffman lookup tables.
    int[] codes = new int[0];

    /// Offsets of distinct lookup tables in {@link #codes} storage.
    int[] trees = new int[0];

    /// Initializes the Huffman tree group.
    ///
    /// @param group POJO to be initialised
    /// @param alphabetSize the maximal alphabet size in this group
    /// @param n number of Huffman codes
    static void init(HuffmanTreeGroup group, int alphabetSize, int n) {
        group.alphabetSize = alphabetSize;
        group.codes = new int[n * Huffman.HUFFMAN_MAX_TABLE_SIZE];
        group.trees = new int[n];
    }

    /// Decodes Huffman trees from input stream and constructs lookup tables.
    ///
    /// @param group target POJO
    /// @param br data source
    static void decode(HuffmanTreeGroup group, BitReader br) {
        int next = 0;
        int n = group.trees.length;
        for (int i = 0; i < n; i++) {
            group.trees[i] = next;
            Decode.readHuffmanCode(group.alphabetSize, group.codes, next, br);
            next += Huffman.HUFFMAN_MAX_TABLE_SIZE;
        }
    }
}
