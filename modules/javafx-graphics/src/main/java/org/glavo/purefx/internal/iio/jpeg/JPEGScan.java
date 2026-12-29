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
import java.io.EOFException;
import java.io.IOException;
import java.util.Arrays;
import java.util.function.IntConsumer;

import static org.glavo.purefx.internal.iio.jpeg.JPEGComponent.ZIGZAG;

/** One entropy-coded scan. Predictor and EOB state do not cross restart markers. */
final class JPEGScan {
    private final JPEGDecoder.Reader input;
    private final JPEGComponent[] components;
    private final HuffmanTable[] dc;
    private final HuffmanTable[] ac;
    private final int start;
    private final int end;
    private final int high;
    private final int low;
    private final boolean progressive;
    private final int[] predictor;
    private final short[] block = new short[64];
    private int eobRun;
    private long buffer;
    private int remaining;
    private boolean hitMarker;
    private boolean hitEof;
    private int markerByte;

    JPEGScan(JPEGDecoder.Reader input, DataInputStream segment, boolean progressive,
            JPEGComponent[] frame, int[][] tables, HuffmanTable[][] huffman) throws IOException {
        this.input = input;
        this.progressive = progressive;
        int count = segment.readUnsignedByte();
        if (count == 0 || count > frame.length) {
            throw new IOException("Invalid JPEG scan component count");
        }
        components = new JPEGComponent[count];
        predictor = new int[count];
        dc = new HuffmanTable[count];
        ac = new HuffmanTable[count];
        int blocks = 0;
        for (int i = 0; i < count; i++) {
            int id = segment.readUnsignedByte();
            int selectors = segment.readUnsignedByte();
            JPEGComponent component = findComponent(frame, id);
            blocks += component.horizontal * component.vertical;
            components[i] = component;
            if ((selectors & 0xcc) != 0) {
                throw new IOException("Invalid JPEG Huffman table selector");
            }
            dc[i] = huffman[0][selectors >> 4];
            ac[i] = huffman[1][selectors & 15];
            if (component.quantization == null) {
                component.quantization = tables[component.tableIndex];
                if (component.quantization == null) {
                    throw new IOException("Missing JPEG quantization table");
                }
            }
        }
        start = segment.readUnsignedByte();
        end = segment.readUnsignedByte();
        int approximation = segment.readUnsignedByte();
        high = approximation >> 4;
        low = approximation & 15;
        if (count > 1 && blocks > 10) {
            throw new IOException("Too many blocks per JPEG MCU");
        }
        if (progressive) {
            if (start > end || end > 63 || (start == 0 ? end != 0 : count != 1)
                    || low > 13 || high > 13 || (high != 0 && high != low + 1)) {
                throw new IOException("Invalid progressive JPEG scan");
            }
        } else if (start != 0 || end != 63 || approximation != 0) {
            throw new IOException("Invalid sequential JPEG scan");
        }
        for (int i = 0; i < count; i++) {
            if ((start == 0 && high == 0 && dc[i] == null) || (end != 0 && ac[i] == null)) {
                throw new IOException("Missing JPEG Huffman table");
            }
            int[] precision = components[i].precision;
            if (start != 0 && precision[0] == -1) {
                throw new IOException("JPEG AC scan before DC scan");
            }
            for (int k = start; k <= end; k++) {
                if (precision[k] != (high == 0 ? -1 : high)) {
                    throw new IOException("Invalid JPEG scan sequence");
                }
                precision[k] = low;
            }
        }
    }

    private static JPEGComponent findComponent(JPEGComponent[] frame, int id) throws IOException {
        for (JPEGComponent component : frame) {
            if (component.id == id) {
                return component;
            }
        }
        throw new IOException("Unknown JPEG component");
    }

    void decode(int columns, int rows, int restartInterval, IntConsumer progress) throws IOException {
        boolean interleaved = components.length > 1;
        if (!interleaved) {
            columns = (components[0].width + 7) / 8;
            rows = (components[0].height + 7) / 8;
        }
        int restart = 0;
        int sinceRestart = 0;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < columns; x++) {
                if (restartInterval != 0 && sinceRestart == restartInterval) {
                    if (eobRun != 0 || nextMarker() != 0xd0 + restart) {
                        throw new IOException("Invalid JPEG restart marker");
                    }
                    restart = (restart + 1) & 7;
                    remaining = 0;
                    buffer = 0;
                    Arrays.fill(predictor, 0);
                    sinceRestart = 0;
                }
                for (int i = 0; i < components.length; i++) {
                    JPEGComponent component = components[i];
                    int h = interleaved ? component.horizontal : 1;
                    int v = interleaved ? component.vertical : 1;
                    for (int by = 0; by < v; by++) {
                        for (int bx = 0; bx < h; bx++) {
                            decodeBlock(i, x * h + bx, y * v + by);
                        }
                    }
                }
                sinceRestart++;
            }
            if (progress != null) {
                progress.accept(50 * (y + 1) / rows);
            }
        }
        if (eobRun != 0) {
            throw new IOException("JPEG EOB run exceeds scan");
        }
    }

    private void decodeBlock(int i, int x, int y) throws IOException {
        JPEGComponent component = components[i];
        short[] data = progressive ? component.coefficients : block;
        int offset = progressive ? y * 8 * component.stride + x * 64 : 0;
        if (!progressive) {
            Arrays.fill(block, (short) 0);
        }
        if (start == 0) {
            if (high == 0) {
                int size = dc[i].decode(this);
                if (size > 11) {
                    throw new IOException("Invalid JPEG DC difference");
                }
                predictor[i] += signed(size);
                data[offset] = coefficient(predictor[i] << low);
            } else {
                data[offset] |= bits(1) << low;
            }
        }
        if (end != 0) {
            if (high == 0) {
                decodeAc(ac[i], data, offset);
            } else {
                refineAc(ac[i], data, offset);
            }
        }
        if (!progressive) {
            component.inverseTransform(block, 0, x, y);
        }
    }

    private void decodeAc(HuffmanTable table, short[] data, int offset) throws IOException {
        if (eobRun > 0) {
            eobRun--;
            return;
        }
        int k = Math.max(start, 1);
        while (k <= end) {
            int symbol = table.decode(this);
            int zeros = symbol >> 4;
            int size = symbol & 15;
            if (size == 0 && zeros != 15) {
                if (!progressive && zeros != 0) {
                    throw new IOException("Invalid JPEG sequential EOB");
                }
                eobRun = (1 << zeros) + bits(zeros) - 1;
                return;
            }
            k += zeros;
            if (k > end || size > 10) {
                throw new IOException("Invalid JPEG AC coefficient");
            }
            if (size > 0) {
                data[offset + ZIGZAG[k]] = coefficient(signed(size) << low);
            }
            k++;
        }
    }

    private void refineAc(HuffmanTable table, short[] data, int offset) throws IOException {
        int step = 1 << low;
        int k = start;
        while (eobRun == 0 && k <= end) {
            int symbol = table.decode(this);
            int zeros = symbol >> 4;
            int size = symbol & 15;
            if (size == 0 && zeros != 15) {
                eobRun = (1 << zeros) + bits(zeros);
                break;
            }
            if (size > 1) {
                throw new IOException("Invalid JPEG AC refinement");
            }
            int value = size == 0 ? 0 : bits(1) == 1 ? step : -step;
            // Only previously zero coefficients count toward the run length.
            while (true) {
                if (k > end) {
                    throw new IOException("JPEG refinement run exceeds spectral band");
                }
                int index = offset + ZIGZAG[k++];
                if (data[index] != 0) {
                    refine(data, index, step);
                } else if (zeros-- == 0) {
                    data[index] = (short) value;
                    break;
                }
            }
        }
        if (eobRun > 0) {
            while (k <= end) {
                int index = offset + ZIGZAG[k++];
                if (data[index] != 0) {
                    refine(data, index, step);
                }
            }
            eobRun--;
        }
    }

    private void refine(short[] data, int index, int step) throws IOException {
        if (bits(1) != 0) {
            data[index] = coefficient(data[index] + (data[index] > 0 ? step : -step));
        }
    }

    private static short coefficient(int value) throws IOException {
        if (value != (short) value) {
            throw new IOException("JPEG coefficient out of range");
        }
        return (short) value;
    }

    private int signed(int size) throws IOException {
        if (size == 0) {
            return 0;
        }
        int value = bits(size);
        return value < (1 << (size - 1)) ? value - (1 << size) + 1 : value;
    }

    int nextMarker() throws IOException {
        if (hitMarker) {
            hitMarker = false;
            return markerByte;
        }
        return JPEGDecoder.readMarker(input);
    }

    private void fill() throws IOException {
        if (hitMarker || hitEof)
            return;
        while (remaining <= 56) {
            int value;
            try {
                value = input.readUnsignedByte();
            } catch (EOFException eof) {
                hitEof = true;
                return;
            }
            if (value == 0xff) {
                int next;
                try {
                    do {
                        next = input.readUnsignedByte();
                    } while (next == 0xff);
                } catch (EOFException eof) {
                    hitEof = true;
                    return;
                }
                if (next != 0) {
                    hitMarker = true;
                    markerByte = next;
                    return;
                }
            }
            buffer = (buffer << 8) | value;
            remaining += 8;
        }
    }

    int peek9() throws IOException {
        if (remaining < 9 && !hitMarker && !hitEof) {
            fill();
        }
        if (remaining < 9) {
            return -1;
        }
        return (int) ((buffer >>> (remaining - 9)) & 0x1ff);
    }

    void dropBits(int count) {
        remaining -= count;
    }

    int bits(int size) throws IOException {
        if (size == 0) {
            return 0;
        }
        if (remaining < size) {
            fill();
            if (remaining < size) {
                throw new IOException(hitEof
                        ? "Unexpected end of JPEG scan"
                        : "Unexpected marker in JPEG scan");
            }
        }
        remaining -= size;
        return (int) ((buffer >>> remaining) & ((1L << size) - 1));
    }
}
