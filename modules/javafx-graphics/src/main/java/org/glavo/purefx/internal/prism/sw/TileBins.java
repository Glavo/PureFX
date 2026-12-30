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

package org.glavo.purefx.internal.prism.sw;

import java.util.Arrays;

/// Four 64-bit command masks per tile preserve painter order without per-tile lists.
final class TileBins implements PureRasterWorkers.Task {
    static final int SIZE = 32;
    static final int PARALLEL_TILES = 64;
    static final int CAPACITY = 256;
    private static final int WORDS = CAPACITY / Long.SIZE;
    private int columns;
    private int[] dirty;
    private long[] bits;
    private int count;
    private RasterCommands batch;

    void clear() {
        dirty = null;
        bits = null;
    }

    void render(RasterCommands commands, int width, int height) {
        columns = (width + SIZE - 1) / SIZE;
        int tiles = columns * ((height + SIZE - 1) / SIZE);
        if (dirty == null || dirty.length < tiles) {
            dirty = new int[tiles];
            bits = new long[tiles * WORDS];
        }
        batch = commands;
        count = 0;
        for (int i = 0; i < batch.size; i++) {
            int x0 = batch.left[i], y0 = batch.top[i], x1 = batch.right[i], y1 = batch.bottom[i];
            if (x0 >= x1)
                continue;
            boolean replaces = batch.replaces(i);
            for (int y = y0 / SIZE; y <= (y1 - 1) / SIZE; y++) {
                for (int x = x0 / SIZE; x <= (x1 - 1) / SIZE; x++) {
                    int id = y * columns + x;
                    int base = id * WORDS;
                    if ((bits[base] | bits[base + 1] | bits[base + 2] | bits[base + 3]) == 0)
                        dirty[count++] = id;
                    if (replaces && x0 <= x * SIZE && y0 <= y * SIZE &&
                            x1 >= Math.min(width, (x + 1) * SIZE) && y1 >= Math.min(height, (y + 1) * SIZE)) {
                        Arrays.fill(bits, base, base + WORDS, 0L);
                    }
                    bits[base + (i >>> 6)] |= 1L << i;
                }
            }
        }
        try {
            if (count < PARALLEL_TILES || PureRasterWorkers.lanes() == 1) {
                for (int n = 0; n < count; n++)
                    run(n);
            } else {
                PureRasterWorkers.run(count, this);
            }
        } finally {
            for (int n = 0; n < count; n++) {
                int base = dirty[n] * WORDS;
                Arrays.fill(bits, base, base + WORDS, 0L);
            }
            batch = null;
        }
    }

    @Override
    public void run(int n) {
        int tile = dirty[n];
        int x = tile % columns * SIZE, y = tile / columns * SIZE;
        for (int w = 0; w < WORDS; w++) {
            long mask = bits[tile * WORDS + w];
            while (mask != 0) {
                int i = w * 64 + Long.numberOfTrailingZeros(mask);
                batch.render(i, Math.max(batch.left[i], x), Math.max(batch.top[i], y),
                        Math.min(batch.right[i], x + SIZE), Math.min(batch.bottom[i], y + SIZE));
                mask &= mask - 1;
            }
        }
    }
}
