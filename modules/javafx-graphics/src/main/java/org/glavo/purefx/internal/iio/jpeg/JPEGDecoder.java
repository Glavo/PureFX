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

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.function.IntConsumer;

import static org.glavo.purefx.internal.iio.jpeg.JPEGComponent.ZIGZAG;
import static org.glavo.purefx.internal.iio.jpeg.JPEGComponent.clamp;

/** Single-frame, 8-bit Huffman JPEG decoder. The caller owns the input stream. */
public final class JPEGDecoder {
    /** Pixels per inch when absolute, or relative horizontal and vertical densities otherwise. */
    public record Density(double x, double y, boolean absolute) {}

    /** Shared buffered reader used by both marker parsing and entropy-coded scans. */
    static final class Reader {
        private final InputStream source;
        private final byte[] buf = new byte[8192];
        private int pos;
        private int limit;

        Reader(InputStream source) {
            this.source = source;
        }

        int readUnsignedByte() throws IOException {
            if (pos >= limit)
                refill();
            return buf[pos++] & 255;
        }

        int readUnsignedShort() throws IOException {
            return (readUnsignedByte() << 8) | readUnsignedByte();
        }

        void readFully(byte[] dst) throws IOException {
            int offset = 0;
            int remaining = dst.length;
            while (remaining > 0) {
                if (pos >= limit)
                    refill();
                int chunk = Math.min(remaining, limit - pos);
                System.arraycopy(buf, pos, dst, offset, chunk);
                pos += chunk;
                offset += chunk;
                remaining -= chunk;
            }
        }

        private void refill() throws IOException {
            pos = 0;
            limit = source.read(buf, 0, buf.length);
            if (limit <= 0)
                throw new EOFException("Unexpected end of JPEG stream");
        }
    }

    private static final long MEMORY_LIMIT = Math.min(512L << 20, Runtime.getRuntime().maxMemory() / 2);
    private static final int SOS = 0xda;
    private static final int EOI = 0xd9;

    private final Reader input;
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
        input = new Reader(source);
        if (input.readUnsignedShort() != 0xffd8 || nextScan(-1) != SOS || frame == null) {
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
        JPEGScan scan;
        do {
            if (++scans > 512) {
                throw new IOException("Too many JPEG scans");
            }
            DataInputStream header = new DataInputStream(new ByteArrayInputStream(readSegment()));
            scan = new JPEGScan(input, header, progressive, frame, quantization, huffman);
            requireEnd(header);
            scan.decode(columns, rows, restartInterval, scans == 1 ? progress : null);
        } while (nextScan(scan.nextMarker()) != EOI);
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

    static int readMarker(Reader input) throws IOException {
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

    private int nextScan(int firstMarker) throws IOException {
        int marker = firstMarker;
        while (true) {
            if (marker < 0) {
                marker = readMarker(input);
            }
            if (marker == SOS || marker == EOI) {
                return marker;
            }
            byte[] bytes = readSegment();
            if (marker >= 0xe0 && marker <= 0xef) {
                metadata.read(marker, bytes);
                marker = -1;
                continue;
            }
            DataInputStream segment = new DataInputStream(new ByteArrayInputStream(bytes));
            switch (marker) {
                case 0xc0, 0xc1, 0xc2 -> readFrame(segment, marker == 0xc2);
                case 0xc4 -> readHuffman(segment);
                case 0xdb -> readQuantization(segment);
                case 0xdd -> restartInterval = segment.readUnsignedShort();
                case 0xfe -> {
                    marker = -1;
                    continue;
                } // COM
                default -> throw new IOException("Unsupported JPEG marker: " + Integer.toHexString(marker));
            }
            requireEnd(segment);
            marker = -1;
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
        if (frame.length == 1) {
            JPEGComponent c0 = frame[0];
            byte[] s0 = c0.samples;
            int stride0 = c0.stride;
            for (int y = 0; y < height; y++) {
                System.arraycopy(s0, y * stride0, output, y * width, width);
                progress.accept(50 + 49 * (y + 1) / height);
            }
            return output;
        }
        if (!four && !rgb) {
            JPEGComponent c0 = frame[0], c1 = frame[1], c2 = frame[2];
            if (c0.horizontal == maxH && c0.vertical == maxV
                    && c1.horizontal == c2.horizontal && c1.vertical == c2.vertical) {
                if (c1.horizontal == maxH && c1.vertical == maxV) {
                    writeYCbCr444(output, c0, c1, c2, progress);
                    return output;
                }
                if (maxH == 2 && maxV == 1 && c1.horizontal == 1 && c1.vertical == 1
                        && c1.width > 2 && c2.width > 2) {
                    writeYCbCr422(output, c0, c1, c2, progress);
                    return output;
                }
                if (maxH == 2 && maxV == 2 && c1.horizontal == 1 && c1.vertical == 1
                        && c1.width > 2 && c2.width > 2) {
                    writeYCbCr420(output, c0, c1, c2, progress);
                    return output;
                }
            }
        }
        int pos = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int a = frame[0].sample(x, y, maxH, maxV);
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

    private static void writePixelYCbCr(byte[] output, int pos, int yVal, int cbVal, int crVal) {
        int cb = cbVal - 128;
        int cr = crVal - 128;
        output[pos] = (byte) clamp(yVal + ((91881 * cr + 32768) >> 16));
        output[pos + 1] = (byte) clamp(yVal - ((22554 * cb + 46802 * cr + 32767) >> 16));
        output[pos + 2] = (byte) clamp(yVal + ((116130 * cb + 32768) >> 16));
    }

    private void writeYCbCr444(byte[] output, JPEGComponent c0, JPEGComponent c1, JPEGComponent c2,
            IntConsumer progress) {
        byte[] s0 = c0.samples, s1 = c1.samples, s2 = c2.samples;
        int st0 = c0.stride, st1 = c1.stride, st2 = c2.stride;
        int pos = 0;
        for (int y = 0; y < height; y++) {
            int r0 = y * st0, r1 = y * st1, r2 = y * st2;
            for (int x = 0; x < width; x++, pos += 3) {
                writePixelYCbCr(output, pos, s0[r0 + x] & 255, s1[r1 + x] & 255, s2[r2 + x] & 255);
            }
            progress.accept(50 + 49 * (y + 1) / height);
        }
    }

    private void writeYCbCr422(byte[] output, JPEGComponent c0, JPEGComponent c1, JPEGComponent c2,
            IntConsumer progress) {
        byte[] s0 = c0.samples, s1 = c1.samples, s2 = c2.samples;
        int st0 = c0.stride, st1 = c1.stride, st2 = c2.stride;
        int cw = c1.width;
        int pos = 0;
        for (int y = 0; y < height; y++) {
            int r0 = y * st0, r1 = y * st1, r2 = y * st2;
            writePixelYCbCr(output, pos, s0[r0] & 255, s1[r1] & 255, s2[r2] & 255);
            pos += 3;
            int x = 1;
            int limit = Math.min(width, (cw - 1) * 2);
            for (; x + 1 < limit; x += 2, pos += 6) {
                int k = x >> 1;
                int cb0 = s1[r1 + k] & 255, cb1 = s1[r1 + k + 1] & 255;
                int cr0 = s2[r2 + k] & 255, cr1 = s2[r2 + k + 1] & 255;
                writePixelYCbCr(output, pos, s0[r0 + x] & 255,
                        (cb0 * 3 + cb1 + 2) >> 2, (cr0 * 3 + cr1 + 2) >> 2);
                writePixelYCbCr(output, pos + 3, s0[r0 + x + 1] & 255,
                        (cb0 + cb1 * 3 + 1) >> 2, (cr0 + cr1 * 3 + 1) >> 2);
            }
            for (; x < width; x++, pos += 3) {
                int sx = Math.max(0, 2 * x - 1);
                int left = sx >> 2;
                int right = Math.min(left + 1, cw - 1);
                int wx = sx & 3;
                int wxl = 4 - wx;
                int cb = (wxl * (s1[r1 + left] & 255) + wx * (s1[r1 + right] & 255) + 1 + (x & 1)) >> 2;
                int cr = (wxl * (s2[r2 + left] & 255) + wx * (s2[r2 + right] & 255) + 1 + (x & 1)) >> 2;
                writePixelYCbCr(output, pos, s0[r0 + x] & 255, cb, cr);
            }
            progress.accept(50 + 49 * (y + 1) / height);
        }
    }

    private void writeYCbCr420(byte[] output, JPEGComponent c0, JPEGComponent c1, JPEGComponent c2,
            IntConsumer progress) {
        byte[] s0 = c0.samples, s1 = c1.samples, s2 = c2.samples;
        int st0 = c0.stride, st1 = c1.stride, st2 = c2.stride;
        int cw = c1.width, ch = c1.height;
        int pos = 0;
        for (int y = 0; y < height; y++) {
            int sy = Math.max(0, 2 * y - 1);
            int top = sy >> 2;
            int bottom = Math.min(top + 1, ch - 1);
            int wy = sy & 3;
            int wt = 4 - wy;
            int r0 = y * st0;
            int r1t = top * st1, r1b = bottom * st1;
            int r2t = top * st2, r2b = bottom * st2;
            int cbL = wt * (s1[r1t] & 255) + wy * (s1[r1b] & 255);
            int crL = wt * (s2[r2t] & 255) + wy * (s2[r2b] & 255);
            writePixelYCbCr(output, pos, s0[r0] & 255, (cbL * 4 + 8) >> 4, (crL * 4 + 8) >> 4);
            pos += 3;
            int x = 1;
            int limit = Math.min(width, (cw - 1) * 2);
            for (; x + 1 < limit; x += 2, pos += 6) {
                int k = x >> 1;
                int cbR = wt * (s1[r1t + k + 1] & 255) + wy * (s1[r1b + k + 1] & 255);
                int crR = wt * (s2[r2t + k + 1] & 255) + wy * (s2[r2b + k + 1] & 255);
                writePixelYCbCr(output, pos, s0[r0 + x] & 255,
                        (cbL * 3 + cbR + 7) >> 4, (crL * 3 + crR + 7) >> 4);
                writePixelYCbCr(output, pos + 3, s0[r0 + x + 1] & 255,
                        (cbL + cbR * 3 + 8) >> 4, (crL + crR * 3 + 8) >> 4);
                cbL = cbR;
                crL = crR;
            }
            for (; x < width; x++, pos += 3) {
                int sx = Math.max(0, 2 * x - 1);
                int left = sx >> 2;
                int right = Math.min(left + 1, cw - 1);
                int wx = sx & 3;
                int wxl = 4 - wx;
                int rounding = 8 - (x & 1);
                int cb0 = wt * (s1[r1t + left] & 255) + wy * (s1[r1b + left] & 255);
                int cb1 = wt * (s1[r1t + right] & 255) + wy * (s1[r1b + right] & 255);
                int cr0 = wt * (s2[r2t + left] & 255) + wy * (s2[r2b + left] & 255);
                int cr1 = wt * (s2[r2t + right] & 255) + wy * (s2[r2b + right] & 255);
                writePixelYCbCr(output, pos, s0[r0 + x] & 255,
                        (wxl * cb0 + wx * cb1 + rounding) >> 4,
                        (wxl * cr0 + wx * cr1 + rounding) >> 4);
            }
            progress.accept(50 + 49 * (y + 1) / height);
        }
    }
}
