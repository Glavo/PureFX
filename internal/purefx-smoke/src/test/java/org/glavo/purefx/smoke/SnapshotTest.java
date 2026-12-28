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

package org.glavo.purefx.smoke;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

final class SnapshotTest {
    @Test
    void modenaMatchesAcrossThreads() throws IOException {
        compare("modena", 864, 512);
    }

    @Test
    void tilesMatchReferenceAndEachOther() throws IOException {
        var pixels = compare("tiles", 517, 317);
        for (int y = 0; y < 317; y++) {
            for (int x = 0; x < 517; x++) {
                int expected = reference(x, y);
                int actual = pixels.getInt();
                if (expected != actual) {
                    fail("tiles at (%d,%d): expected %08x, got %08x".formatted(x, y, expected, actual));
                }
            }
        }
    }

    private static int reference(int x, int y) {
        if (x >= 255 && x < 258 && y >= 7 && y < 310)
            return 0xff327f45;
        if (x >= 18 && x < 497 && y >= 127 && y < 138)
            return 0xffb22846;
        if (x >= 89 && x < 346 && y >= 61 && y < 254)
            return 0;
        return ((x / 37) ^ (y / 29)) % 2 == 0 ? 0xff000080 : 0xffffd700;
    }

    private static ByteBuffer compare(String name, int width, int height) throws IOException {
        byte[] single = read(name, 1);
        byte[] parallel = read(name, 4);
        assertEquals(width * height * 4, single.length, name + " with one thread");
        assertEquals(single.length, parallel.length, name + " with four threads");
        int index = Arrays.mismatch(single, parallel);
        var pixels = ByteBuffer.wrap(single).order(ByteOrder.LITTLE_ENDIAN);
        if (index >= 0) {
            int offset = index & ~3;
            int other = ByteBuffer.wrap(parallel).order(ByteOrder.LITTLE_ENDIAN).getInt(offset);
            fail("%s at (%d,%d): 1 thread %08x, 4 threads %08x".formatted(
                    name, index / 4 % width, index / 4 / width, pixels.getInt(offset), other));
        }
        return pixels;
    }

    private static byte[] read(String name, int threads) throws IOException {
        Path directory = Path.of(System.getProperty("purefx.snapshot." + threads));
        return Files.readAllBytes(directory.resolve(name + ".bgra"));
    }
}
