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

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/// Pure-Java streaming decoder for uncompressed PCM/IEEE-float WAV (including WAVE_FORMAT_EXTENSIBLE).
public final class WavDecoder implements AutoCloseable {
    private static final int FORMAT_PCM = 0x0001;
    private static final int FORMAT_IEEE_FLOAT = 0x0003;
    private static final int FORMAT_EXTENSIBLE = 0xFFFE;

    private final byte[] data;
    private final int dataOffset;
    private final int dataLength;
    private final int formatTag;
    private final int channels;
    private final int sampleRate;
    private final int bitsPerSample;
    private final int blockAlign;
    private final long totalFrames;
    private final Map<String, Object> metadata;
    private long framePosition;

    private WavDecoder(byte[] data, int dataOffset, int dataLength, int formatTag, int channels,
            int sampleRate, int bitsPerSample, int blockAlign, Map<String, Object> metadata) {
        this.data = data;
        this.dataOffset = dataOffset;
        this.dataLength = dataLength;
        this.formatTag = formatTag;
        this.channels = channels;
        this.sampleRate = sampleRate;
        this.bitsPerSample = bitsPerSample;
        this.blockAlign = blockAlign;
        this.totalFrames = blockAlign > 0 ? dataLength / blockAlign : 0;
        this.metadata = Map.copyOf(metadata);
    }

    public static WavDecoder open(InputStream input) throws IOException {
        return parse(input.readAllBytes());
    }

    public static WavDecoder parse(byte[] bytes) throws IOException {
        if (bytes.length < 12) {
            throw new EOFException("WAV header too short");
        }
        String riff = ascii(bytes, 0, 4);
        String wave = ascii(bytes, 8, 4);
        if (!"RIFF".equals(riff) || !"WAVE".equals(wave)) {
            throw new IOException("Invalid RIFF/WAVE header");
        }

        int pos = 12;
        boolean hasFmt = false;
        boolean hasData = false;
        int formatTag = 0;
        int channels = 0;
        int sampleRate = 0;
        int bitsPerSample = 0;
        int blockAlign = 0;
        int dataOffset = 0;
        int dataLength = 0;
        Map<String, Object> meta = new HashMap<>();

        while (pos + 8 <= bytes.length) {
            String chunkId = ascii(bytes, pos, 4);
            long chunkSize = u32le(bytes, pos + 4);
            pos += 8;
            if (chunkSize < 0 || pos + chunkSize > bytes.length) {
                if ("data".equals(chunkId) && chunkSize > 0) {
                    // Truncated stream or placeholder size; clamp to available bytes.
                    chunkSize = bytes.length - pos;
                } else {
                    break;
                }
            }
            int size = (int) chunkSize;
            switch (chunkId) {
                case "fmt " -> {
                    if (size < 16) {
                        throw new IOException("WAV fmt chunk too short: " + size);
                    }
                    formatTag = u16le(bytes, pos);
                    channels = u16le(bytes, pos + 2);
                    sampleRate = (int) u32le(bytes, pos + 4);
                    blockAlign = u16le(bytes, pos + 12);
                    bitsPerSample = u16le(bytes, pos + 14);
                    if (formatTag == FORMAT_EXTENSIBLE) {
                        if (size < 40) {
                            throw new IOException("WAVE_FORMAT_EXTENSIBLE fmt chunk too short");
                        }
                        int subFormat = u16le(bytes, pos + 24);
                        int validBits = u16le(bytes, pos + 18);
                        if (validBits > 0 && validBits <= bitsPerSample
                                && (subFormat == FORMAT_PCM || subFormat == FORMAT_IEEE_FLOAT)) {
                            formatTag = subFormat;
                        } else if (subFormat == FORMAT_PCM || subFormat == FORMAT_IEEE_FLOAT) {
                            formatTag = subFormat;
                        } else {
                            throw new IOException("Unsupported WAVE_FORMAT_EXTENSIBLE subformat: " + subFormat);
                        }
                    }
                    hasFmt = true;
                }
                case "data" -> {
                    dataOffset = pos;
                    dataLength = size;
                    hasData = true;
                }
                case "LIST" -> parseListChunk(bytes, pos, size, meta);
                default -> {
                }
            }
            pos += size + (size & 1);
        }

        if (!hasFmt || !hasData) {
            throw new IOException("WAV missing required fmt or data chunk");
        }
        if (channels <= 0 || sampleRate <= 0) {
            throw new IOException("Invalid WAV channel count or sample rate");
        }
        if (formatTag != FORMAT_PCM && formatTag != FORMAT_IEEE_FLOAT) {
            throw new IOException("Unsupported WAV format tag: " + formatTag);
        }
        if (formatTag == FORMAT_PCM && bitsPerSample != 8 && bitsPerSample != 16 && bitsPerSample != 24
                && bitsPerSample != 32) {
            throw new IOException("Unsupported PCM bit depth: " + bitsPerSample);
        }
        if (formatTag == FORMAT_IEEE_FLOAT && bitsPerSample != 32 && bitsPerSample != 64) {
            throw new IOException("Unsupported IEEE float bit depth: " + bitsPerSample);
        }
        int minBlockAlign = channels * (bitsPerSample / 8);
        if (blockAlign < minBlockAlign) {
            blockAlign = minBlockAlign;
        }
        WavDecoder decoder = new WavDecoder(bytes, dataOffset, dataLength, formatTag, channels, sampleRate,
                bitsPerSample, blockAlign, meta);
        return decoder;
    }

    private static void parseListChunk(byte[] bytes, int offset, int size, Map<String, Object> meta) {
        if (size < 4 || !"INFO".equals(ascii(bytes, offset, 4))) {
            return;
        }
        int pos = offset + 4;
        int end = offset + size;
        while (pos + 8 <= end) {
            String id = ascii(bytes, pos, 4);
            long len = u32le(bytes, pos + 4);
            pos += 8;
            if (len < 0 || pos + len > end) {
                break;
            }
            String value = readZString(bytes, pos, (int) len);
            if (!value.isEmpty()) {
                switch (id) {
                    case "INAM" -> meta.put("title", value);
                    case "IART" -> meta.put("artist", value);
                    case "IPRD" -> meta.put("album", value);
                    case "ICMT" -> meta.put("comment", value);
                    case "IGNR" -> meta.put("genre", value);
                    case "ICRD" -> meta.put("year", value);
                    default -> meta.put(id.toLowerCase(Locale.ROOT), value);
                }
            }
            pos += (int) len + ((int) len & 1);
        }
    }

    public int channels() {
        return channels;
    }

    public int sampleRate() {
        return sampleRate;
    }

    public int bitsPerSample() {
        return bitsPerSample;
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

    public long framePosition() {
        return framePosition;
    }

    public void seekFrames(long frame) {
        framePosition = Math.clamp(frame, 0, totalFrames);
    }

    public void seekSeconds(double seconds) {
        seekFrames((long) Math.floor(Math.max(0.0, seconds) * sampleRate));
    }

    /// Reads up to {@code maxFrames} interleaved Float32 samples into {@code output}.
    /// Returns the number of frames read, or -1 at end-of-stream.
    public int readFrames(float[] output, int maxFrames) {
        long remaining = totalFrames - framePosition;
        if (remaining <= 0) {
            return -1;
        }
        int toRead = (int) Math.min(remaining, Math.min(maxFrames, output.length / channels));
        if (toRead <= 0) {
            return 0;
        }
        int sampleBytes = bitsPerSample / 8;
        int out = 0;
        for (int f = 0; f < toRead; f++) {
            int base = dataOffset + (int) ((framePosition + f) * blockAlign);
            for (int c = 0; c < channels; c++) {
                int p = base + c * sampleBytes;
                output[out++] = decodeSample(data, p, formatTag, bitsPerSample);
            }
        }
        framePosition += toRead;
        return toRead;
    }

    private static float decodeSample(byte[] b, int p, int formatTag, int bits) {
        if (formatTag == FORMAT_IEEE_FLOAT) {
            if (bits == 32) {
                return Float.intBitsToFloat(i32le(b, p));
            }
            return (float) Double.longBitsToDouble(i64le(b, p));
        }
        return switch (bits) {
            case 8 -> ((b[p] & 0xff) - 128) / 128.0f;
            case 16 -> i16le(b, p) / 32768.0f;
            case 24 -> {
                int v = (b[p] & 0xff) | ((b[p + 1] & 0xff) << 8) | (b[p + 2] << 16);
                yield v / 8388608.0f;
            }
            case 32 -> i32le(b, p) / 2147483648.0f;
            default -> 0.0f;
        };
    }

    /// Reads the entire stream into a freshly allocated interleaved Float32 array.
    public float[] readAllFrames() {
        long samples = Math.multiplyExact(totalFrames, channels);
        float[] all = new float[Math.toIntExact(samples)];
        seekFrames(0);
        int read = readFrames(all, (int) totalFrames);
        return read == totalFrames ? all : java.util.Arrays.copyOf(all, Math.max(0, read) * channels);
    }

    @Override
    public void close() {}

    /// Helper for creating simple PCM16 WAV bytes (used by tests and smoke tooling).
    public static byte[] encodePcm16(float[] interleaved, int channels, int sampleRate) {
        int dataBytes = interleaved.length * 2;
        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + dataBytes);
        writeAscii(out, "RIFF");
        writeI32le(out, 36 + dataBytes);
        writeAscii(out, "WAVE");
        writeAscii(out, "fmt ");
        writeI32le(out, 16);
        writeI16le(out, FORMAT_PCM);
        writeI16le(out, channels);
        writeI32le(out, sampleRate);
        writeI32le(out, sampleRate * channels * 2);
        writeI16le(out, channels * 2);
        writeI16le(out, 16);
        writeAscii(out, "data");
        writeI32le(out, dataBytes);
        for (float sample : interleaved) {
            int s = Math.round(Math.clamp(sample, -1.0f, 1.0f) * 32767.0f);
            out.write(s & 0xff);
            out.write((s >>> 8) & 0xff);
        }
        return out.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream out, String s) {
        for (int i = 0; i < s.length(); i++)
            out.write(s.charAt(i));
    }

    private static void writeI16le(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >>> 8) & 0xff);
    }

    private static void writeI32le(ByteArrayOutputStream out, int v) {
        out.write(v & 0xff);
        out.write((v >>> 8) & 0xff);
        out.write((v >>> 16) & 0xff);
        out.write((v >>> 24) & 0xff);
    }

    private static String ascii(byte[] b, int off, int len) {
        return new String(b, off, len, StandardCharsets.US_ASCII);
    }

    private static String readZString(byte[] b, int off, int len) {
        int end = off + len;
        while (end > off && b[end - 1] == 0)
            end--;
        return new String(b, off, end - off, StandardCharsets.UTF_8).trim();
    }

    private static int u16le(byte[] b, int p) {
        return (b[p] & 0xff) | ((b[p + 1] & 0xff) << 8);
    }

    private static short i16le(byte[] b, int p) {
        return (short) u16le(b, p);
    }

    private static int i32le(byte[] b, int p) {
        return (b[p] & 0xff) | ((b[p + 1] & 0xff) << 8) | ((b[p + 2] & 0xff) << 16) | ((b[p + 3] & 0xff) << 24);
    }

    private static long u32le(byte[] b, int p) {
        return Integer.toUnsignedLong(i32le(b, p));
    }

    private static long i64le(byte[] b, int p) {
        return (b[p] & 0xffL) | ((b[p + 1] & 0xffL) << 8) | ((b[p + 2] & 0xffL) << 16) | ((b[p + 3] & 0xffL) << 24)
                | ((b[p + 4] & 0xffL) << 32) | ((b[p + 5] & 0xffL) << 40) | ((b[p + 6] & 0xffL) << 48)
                | ((b[p + 7] & 0xffL) << 56);
    }
}
