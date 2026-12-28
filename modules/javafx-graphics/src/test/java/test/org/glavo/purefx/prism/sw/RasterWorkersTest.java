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

package test.org.glavo.purefx.prism.sw;

import org.glavo.purefx.internal.prism.sw.PureRasterWorkers;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RasterWorkersTest {
    @Test
    void publishesResultsAndRecoversFromFailedBatches() {
        int[] hits = new int[501];
        for (int n = 0; n < 100; n++) {
            PureRasterWorkers.run(hits.length, i -> PureRasterWorkers.run(2, j -> hits[i] += j));
        }
        for (int value : hits)
            assertEquals(100, value);
        assertThrows(IllegalStateException.class, () -> PureRasterWorkers.run(300, i -> {
            if (i == 25)
                throw new IllegalStateException();
        }));
        PureRasterWorkers.run(hits.length, i -> hits[i]++);
        for (int value : hits)
            assertEquals(101, value);
    }
}
