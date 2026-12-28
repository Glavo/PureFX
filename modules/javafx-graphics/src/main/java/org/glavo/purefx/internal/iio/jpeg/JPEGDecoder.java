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

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.IntConsumer;

import static org.glavo.purefx.internal.iio.jpeg.JPEGComponent.ZIGZAG;
import static org.glavo.purefx.internal.iio.jpeg.JPEGComponent.clamp;

/** Single-frame, 8-bit Huffman JPEG decoder. The caller owns the input stream. */
public final class JPEGDecoder {
    /** Pixels per inch when absolute, or relative horizontal and vertical densities otherwise. */
    public record Density(double x, double y, boolean absolute) {}

    private static final long MEMORY_LIMIT = Math.min(512L << 20, Runtime.getRuntime().maxMemory() / 2);
    private static final int SOS = 0xda;
    private static final int EOI = 0xd9;

    private final DataInputStream input;
    private final int[][] quantization = new int[4][];
    private final HuffmanTable[][] huffman = new HuffmanTable[2][4];
    private final JPEGMetadata metadata = new JPEGMetadata();
    private JPEGComponent[] frame;
    private boolean progressive;
    private int width;
    private int height;
    private int maxH;
    private int maxV;
    private int columns;
    private int rows;
    private int restartInterval;
    private int segmentBytes;

    public JPEGDecoder(InputStream source) throws IOException {
        input = new DataInputStream(new BufferedInputStream(source));
        if (input.readUnsignedShort() != 0xffd8 || nextScan() != SOS || frame == null) {
            throw new IOException("Missing JPEG header or scan");
        }
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int bands() {
        return frame.length == 1 ? 1 : 3;
    }

    public Density density() {
        return metadata.density();
    }

    public byte[] decode(int targetWidth, int targetHeight, IntConsumer progress) throws IOException {
        checkMemory(targetWidth, targetHeight);
        for (JPEGComponent component : frame) {
            component.allocate(progressive);
        }
        int scans = 0;
        do {
            if (++scans > 512) {
                throw new IOException("Too many JPEG scans");
            }
            DataInputStream header = new DataInputStream(new ByteArrayInputStream(readSegment()));
            JPEGScan scan = new JPEGScan(input, header, progressive, frame, quantization, huffman);
            requireEnd(header);
            scan.decode(columns, rows, restartInterval, scans == 1 ? progress : null);
        } while (nextScan() != EOI);
        for (JPEGComponent component : frame) {
            component.finish();
        }
        return pixels(progress);
    }

    private void checkMemory(int targetWidth, int targetHeight) throws IOException {
        long source = (long) width * height * bands();
        long bytes = source;
        for (JPEGComponent component : frame) {
            bytes += (long) component.stride * component.rows * (progressive ? 3 : 1);
        }
        if (targetWidth != width || targetHeight != height) {
            long pixels = (long) targetWidth * targetHeight;
            if (targetWidth < 1 || targetHeight < 1 || pixels > MEMORY_LIMIT) {
                throw new IOException("Invalid JPEG target size");
            }
            // Include the output buffer, scaler lookup tables and downsampling row window.
            bytes += pixels * bands() + 24L * (targetWidth + (long) targetHeight) + source;
        }
        if (bytes > MEMORY_LIMIT) {
            throw new IOException("JPEG image exceeds decoder memory limit");
        }
    }

    static int readMarker(DataInputStream input) throws IOException {
        if (input.readUnsignedByte() != 0xff) {
            throw new IOException("Expected JPEG marker");
        }
        int marker;
        do {
            marker = input.readUnsignedByte();
        } while (marker == 0xff);
        return marker;
    }

    private byte[] readSegment() throws IOException {
        int size = input.readUnsignedShort() - 2;
        if (size < 0 || (segmentBytes += size + 2) > (32 << 20)) {
            throw new IOException("Invalid or excessive JPEG segment data");
        }
        byte[] bytes = new byte[size];
        input.readFully(bytes);
        return bytes;
    }

    private static void requireEnd(DataInputStream segment) throws IOException {
        if (segment.available() != 0) {
            throw new IOException("Unexpected trailing JPEG header data");
        }
    }

    private int nextScan() throws IOException {
        while (true) {
            int marker = readMarker(input);
            if (marker == SOS || marker == EOI) {
                return marker;
            }
            byte[] bytes = readSegment();
            if (marker >= 0xe0 && marker <= 0xef) {
                metadata.read(marker, bytes);
                continue;
            }
            DataInputStream segment = new DataInputStream(new ByteArrayInputStream(bytes));
            switch (marker) {
                case 0xc0, 0xc1, 0xc2 -> readFrame(segment, marker == 0xc2);
                case 0xc4 -> readHuffman(segment);
                case 0xdb -> readQuantization(segment);
                case 0xdd -> restartInterval = segment.readUnsignedShort();
                case 0xfe -> {
                    continue;
                } // COM
                default -> throw new IOException("Unsupported JPEG marker: " + Integer.toHexString(marker));
            }
            requireEnd(segment);
        }
    }

    private void readFrame(DataInputStream segment, boolean progressive) throws IOException {
        if (frame != null || segment.readUnsignedByte() != 8) {
            throw new IOException("Unsupported JPEG frame or sample precision");
        }
        this.progressive = progressive;
        height = segment.readUnsignedShort();
        width = segment.readUnsignedShort();
        int count = segment.readUnsignedByte();
        if (width == 0 || height == 0 || (count != 1 && count != 3 && count != 4)) {
            throw new IOException("Invalid JPEG frame dimensions or component count");
        }
        frame = new JPEGComponent[count];
        for (int i = 0; i < count; i++) {
            int id = segment.readUnsignedByte();
            for (int j = 0; j < i; j++) {
                if (frame[j].id == id) {
                    throw new IOException("Duplicate JPEG component");
                }
            }
            JPEGComponent c = new JPEGComponent(id, segment.readUnsignedByte(), segment.readUnsignedByte());
            frame[i] = c;
            maxH = Math.max(maxH, c.horizontal);
            maxV = Math.max(maxV, c.vertical);
        }
        columns = Math.ceilDiv(width, maxH * 8);
        rows = Math.ceilDiv(height, maxV * 8);
        for (JPEGComponent c : frame) {
            c.width = Math.ceilDiv(width * c.horizontal, maxH);
            c.height = Math.ceilDiv(height * c.vertical, maxV);
            c.stride = columns * c.horizontal * 8;
            c.rows = rows * c.vertical * 8;
        }
        checkMemory(width, height);
    }

    private void readQuantization(DataInputStream segment) throws IOException {
        do {
            int id = segment.readUnsignedByte();
            if ((id & 0xec) != 0) {
                throw new IOException("Invalid JPEG quantization table");
            }
            int[] table = new int[64];
            for (int i = 0; i < 64; i++) {
                int value = id < 16 ? segment.readUnsignedByte() : segment.readUnsignedShort();
                if (value == 0) {
                    throw new IOException("Zero JPEG quantization divisor");
                }
                table[ZIGZAG[i]] = value;
            }
            quantization[id & 3] = table;
        } while (segment.available() > 0);
    }

    private void readHuffman(DataInputStream segment) throws IOException {
        do {
            int id = segment.readUnsignedByte();
            if ((id & 0xec) != 0) {
                throw new IOException("Invalid JPEG Huffman table");
            }
            huffman[id >> 4][id & 3] = new HuffmanTable(segment);
        } while (segment.available() > 0);
    }

    private byte[] pixels(IntConsumer progress) throws IOException {
        int transform = metadata.adobeTransform;
        boolean four = frame.length == 4;
        if ((four && transform == 1) || (frame.length == 3 && transform == 2)) {
            throw new IOException("Inconsistent Adobe JPEG color transform");
        }
        boolean rgb = frame.length == 3 && (transform == 0 || (transform == -1 && !metadata.jfif
                && frame[0].id == 'R' && frame[1].id == 'G' && frame[2].id == 'B'));
        byte[] output = new byte[width * height * bands()];
        int pos = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int a = frame[0].sample(x, y, maxH, maxV);
                if (frame.length == 1) {
                    output[pos++] = (byte) a;
                    continue;
                }
                int b = frame[1].sample(x, y, maxH, maxV);
                int c = frame[2].sample(x, y, maxH, maxV);
                if (!rgb && (!four || transform == 2)) {
                    int cb = b - 128;
                    int cr = c - 128;
                    b = clamp(a - ((22554 * cb + 46802 * cr + 32767) >> 16));
                    c = clamp(a + ((116130 * cb + 32768) >> 16));
                    a = clamp(a + ((91881 * cr + 32768) >> 16));
                }
                if (four) {
                    // Adobe stores inverted CMYK. YCCK yields straight CMY but inverted K.
                    int k = frame[3].sample(x, y, maxH, maxV);
                    if (transform == -1) {
                        k = 255 - k;
                    }
                    if (transform != 0) {
                        a = 255 - a;
                        b = 255 - b;
                        c = 255 - c;
                    }
                    a = (a * k + 127) / 255;
                    b = (b * k + 127) / 255;
                    c = (c * k + 127) / 255;
                }
                output[pos++] = (byte) a;
                output[pos++] = (byte) b;
                output[pos++] = (byte) c;
            }
            progress.accept(50 + 49 * (y + 1) / height);
        }
        return output;
    }
}
