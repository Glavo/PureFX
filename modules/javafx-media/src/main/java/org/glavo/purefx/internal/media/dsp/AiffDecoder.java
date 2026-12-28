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

package org.glavo.purefx.internal.media.dsp;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/// Pure-Java decoder for uncompressed AIFF and AIFC (NONE, sowt, fl32, fl64) files.
public final class AiffDecoder implements AutoCloseable {
    private final byte[] data;
    private final int dataOffset;
    private final int channels;
    private final int sampleRate;
    private final int bitsPerSample;
    private final long totalFrames;
    private final String compression;
    private final Map<String, Object> metadata;
    private long framePosition;

    private AiffDecoder(byte[] data, int dataOffset, int channels, int sampleRate, int bitsPerSample,
            long totalFrames, String compression, Map<String, Object> metadata) {
        this.data = data;
        this.dataOffset = dataOffset;
        this.channels = channels;
        this.sampleRate = sampleRate;
        this.bitsPerSample = bitsPerSample;
        this.totalFrames = totalFrames;
        this.compression = compression;
        this.metadata = Map.copyOf(metadata);
    }

    public static AiffDecoder open(InputStream input) throws IOException {
        return parse(input.readAllBytes());
    }

    public static AiffDecoder parse(byte[] bytes) throws IOException {
        if (bytes.length < 12) {
            throw new EOFException("AIFF header too short");
        }
        String form = ascii(bytes, 0, 4);
        String type = ascii(bytes, 8, 4);
        if (!"FORM".equals(form) || (!"AIFF".equals(type) && !"AIFC".equals(type))) {
            throw new IOException("Invalid FORM/AIFF header");
        }
        boolean isAifc = "AIFC".equals(type);
        int pos = 12;
        boolean hasComm = false;
        boolean hasSsnd = false;
        int channels = 0;
        long totalFrames = 0;
        int bitsPerSample = 0;
        int sampleRate = 0;
        String compression = "NONE";
        int ssndOffset = 0;
        int ssndSize = 0;
        Map<String, Object> meta = new HashMap<>();

        while (pos + 8 <= bytes.length) {
            String chunkId = ascii(bytes, pos, 4);
            long chunkSize = u32be(bytes, pos + 4);
            pos += 8;
            if (chunkSize < 0 || pos + chunkSize > bytes.length) {
                break;
            }
            int size = (int) chunkSize;
            switch (chunkId) {
                case "COMM" -> {
                    if (size < 18) {
                        throw new IOException("AIFF COMM chunk too short: " + size);
                    }
                    channels = u16be(bytes, pos);
                    totalFrames = u32be(bytes, pos + 2);
                    bitsPerSample = u16be(bytes, pos + 6);
                    sampleRate = (int) Math.round(readExtended80(bytes, pos + 8));
                    if (isAifc && size >= 22) {
                        compression = ascii(bytes, pos + 18, 4);
                    }
                    hasComm = true;
                }
                case "SSND" -> {
                    if (size < 8) {
                        throw new IOException("AIFF SSND chunk too short");
                    }
                    int offsetField = i32be(bytes, pos);
                    ssndOffset = pos + 8 + offsetField;
                    ssndSize = size - 8 - offsetField;
                    hasSsnd = true;
                }
                case "NAME" -> meta.put("title", asciiTrim(bytes, pos, size));
                case "AUTH" -> meta.put("artist", asciiTrim(bytes, pos, size));
                case "ANNO" -> meta.put("comment", asciiTrim(bytes, pos, size));
                default -> {
                }
            }
            pos += size + (size & 1);
        }

        if (!hasComm || !hasSsnd) {
            throw new IOException("AIFF missing required COMM or SSND chunk");
        }
        if (channels <= 0 || sampleRate <= 0) {
            throw new IOException("Invalid AIFF channel count or sample rate");
        }
        if (!"NONE".equals(compression) && !"sowt".equals(compression)
                && !"fl32".equals(compression) && !"FL32".equals(compression)
                && !"fl64".equals(compression) && !"FL64".equals(compression)) {
            throw new IOException("Unsupported AIFC compression: " + compression);
        }
        int sampleBytes = switch (compression) {
            case "fl32", "FL32" -> 4;
            case "fl64", "FL64" -> 8;
            default -> (bitsPerSample + 7) / 8;
        };
        if (sampleBytes <= 0) {
            throw new IOException("Invalid AIFF sample width");
        }
        long maxAvailableFrames = Math.max(0, ssndSize) / ((long) channels * sampleBytes);
        totalFrames = Math.min(totalFrames, maxAvailableFrames);
        return new AiffDecoder(bytes, ssndOffset, channels, sampleRate, bitsPerSample, totalFrames, compression, meta);
    }

    public int channels() {
        return channels;
    }

    public int sampleRate() {
        return sampleRate;
    }

    public long totalFrames() {
        return totalFrames;
    }

    public double durationSeconds() {
        return sampleRate > 0 ? (double) totalFrames / sampleRate : 0.0;
    }

    public Map<String, Object> metadata() {
        return metadata;
    }

    public void seekFrames(long frame) {
        framePosition = Math.clamp(frame, 0, totalFrames);
    }

    public void seekSeconds(double seconds) {
        seekFrames((long) Math.floor(Math.max(0.0, seconds) * sampleRate));
    }

    public int readFrames(float[] output, int maxFrames) {
        long remaining = totalFrames - framePosition;
        if (remaining <= 0) {
            return -1;
        }
        int toRead = (int) Math.min(remaining, Math.min(maxFrames, output.length / channels));
        if (toRead <= 0) {
            return 0;
        }
        int sampleBytes = switch (compression) {
            case "fl32", "FL32" -> 4;
            case "fl64", "FL64" -> 8;
            default -> (bitsPerSample + 7) / 8;
        };
        int frameBytes = channels * sampleBytes;
        int out = 0;
        for (int f = 0; f < toRead; f++) {
            int base = dataOffset + (int) ((framePosition + f) * frameBytes);
            for (int c = 0; c < channels; c++) {
                int p = base + c * sampleBytes;
                output[out++] = decodeSample(data, p);
            }
        }
        framePosition += toRead;
        return toRead;
    }

    private float decodeSample(byte[] b, int p) {
        return switch (compression) {
            case "fl32", "FL32" -> Float.intBitsToFloat(i32be(b, p));
            case "fl64", "FL64" -> (float) Double.longBitsToDouble(i64be(b, p));
            case "sowt" -> switch (bitsPerSample) {
                case 8 -> b[p] / 128.0f;
                case 16 -> (short) ((b[p] & 0xff) | ((b[p + 1] & 0xff) << 8)) / 32768.0f;
                case 24 -> ((b[p] & 0xff) | ((b[p + 1] & 0xff) << 8) | (b[p + 2] << 16)) / 8388608.0f;
                case 32 -> ((b[p] & 0xff) | ((b[p + 1] & 0xff) << 8) | ((b[p + 2] & 0xff) << 16) | (b[p + 3] << 24))
                        / 2147483648.0f;
                default -> 0.0f;
            };
            default -> switch (bitsPerSample) {
                case 8 -> b[p] / 128.0f;
                case 16 -> (short) (((b[p] & 0xff) << 8) | (b[p + 1] & 0xff)) / 32768.0f;
                case 24 -> ((b[p] << 16) | ((b[p + 1] & 0xff) << 8) | (b[p + 2] & 0xff)) / 8388608.0f;
                case 32 -> i32be(b, p) / 2147483648.0f;
                default -> 0.0f;
            };
        };
    }

    public float[] readAllFrames() {
        long samples = Math.multiplyExact(totalFrames, channels);
        float[] all = new float[Math.toIntExact(samples)];
        seekFrames(0);
        int read = readFrames(all, (int) totalFrames);
        return read == totalFrames ? all : Arrays.copyOf(all, Math.max(0, read) * channels);
    }

    @Override
    public void close() {}

    /// Decodes an 80-bit IEEE 754 extended precision big-endian float used for AIFF sample rates.
    private static double readExtended80(byte[] b, int p) {
        int exp = u16be(b, p);
        boolean neg = (exp & 0x8000) != 0;
        exp &= 0x7FFF;
        long mantissa = i64be(b, p + 2);
        if (exp == 0 && mantissa == 0) {
            return 0.0;
        }
        double value = Math.scalb(unsignedLongToDouble(mantissa), exp - 16383 - 63);
        return neg ? -value : value;
    }

    private static double unsignedLongToDouble(long v) {
        return v >= 0 ? (double) v : ((double) (v >>> 1)) * 2.0 + (v & 1L);
    }

    private static String ascii(byte[] b, int off, int len) {
        return new String(b, off, len, StandardCharsets.US_ASCII);
    }

    private static String asciiTrim(byte[] b, int off, int len) {
        return new String(b, off, len, StandardCharsets.UTF_8).trim();
    }

    private static int u16be(byte[] b, int p) {
        return ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
    }

    private static int i32be(byte[] b, int p) {
        return ((b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
    }

    private static long u32be(byte[] b, int p) {
        return Integer.toUnsignedLong(i32be(b, p));
    }

    private static long i64be(byte[] b, int p) {
        return ((long) i32be(b, p) << 32) | u32be(b, p + 4);
    }
}
