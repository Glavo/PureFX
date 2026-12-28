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

package test.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.glavo.purefx.internal.media.dsp.AiffDecoder;
import org.glavo.purefx.internal.media.dsp.Id3MetadataParser;
import org.glavo.purefx.internal.media.dsp.WavDecoder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WavAiffDecoderTest {
    @Test void wavPcm16RoundTripAndSeek() throws IOException {
        int rate = 8000;
        int frames = 400;
        float[] pcm = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            pcm[i * 2] = (float) Math.sin(2 * Math.PI * 440.0 * i / rate) * 0.5f;
            pcm[i * 2 + 1] = -pcm[i * 2];
        }
        byte[] wav = WavDecoder.encodePcm16(pcm, 2, rate);
        try (WavDecoder dec = WavDecoder.parse(wav)) {
            assertEquals(2, dec.channels());
            assertEquals(rate, dec.sampleRate());
            assertEquals(frames, dec.totalFrames());
            assertEquals(0.05, dec.durationSeconds(), 1e-6);

            float[] all = dec.readAllFrames();
            assertEquals(pcm.length, all.length);
            for (int i = 0; i < pcm.length; i++) {
                assertEquals(pcm[i], all[i], 1e-3f);
            }

            dec.seekFrames(200);
            float[] half = new float[200 * 2];
            assertEquals(200, dec.readFrames(half, 200));
            assertEquals(pcm[400], half[0], 1e-3f);
            assertEquals(-1, dec.readFrames(half, 200));
        }
    }

    @Test void wavPcm8Pcm24Pcm32Float32Float64AndExtensible() throws IOException {
        // PCM 8-bit
        byte[] pcm8 = buildWav(1, 1, 8000, 8, new byte[]{(byte) 128, (byte) 192, (byte) 64});
        try (WavDecoder d = WavDecoder.parse(pcm8)) {
            float[] s = d.readAllFrames();
            assertEquals(0.0f, s[0], 1e-3f);
            assertEquals(0.5f, s[1], 1e-2f);
            assertEquals(-0.5f, s[2], 1e-2f);
        }
        // IEEE Float 32-bit
        ByteArrayOutputStream f32 = new ByteArrayOutputStream();
        int bits = Float.floatToRawIntBits(0.25f);
        f32.write(new byte[]{(byte) bits, (byte) (bits >>> 8), (byte) (bits >>> 16), (byte) (bits >>> 24)});
        try (WavDecoder d = WavDecoder.parse(buildWav(3, 1, 48000, 32, f32.toByteArray()))) {
            assertEquals(0.25f, d.readAllFrames()[0], 1e-6f);
        }
        // IEEE Float 64-bit
        long dbits = Double.doubleToRawLongBits(-0.75);
        byte[] f64 = new byte[8];
        for (int i = 0; i < 8; i++) f64[i] = (byte) (dbits >>> (8 * i));
        try (WavDecoder d = WavDecoder.parse(buildWav(3, 1, 48000, 64, f64))) {
            assertEquals(-0.75f, d.readAllFrames()[0], 1e-6f);
        }
        // PCM 24-bit
        byte[] pcm24 = new byte[]{0x00, 0x00, 0x40}; // +0.5
        try (WavDecoder d = WavDecoder.parse(buildWav(1, 1, 48000, 24, pcm24))) {
            assertEquals(0.5f, d.readAllFrames()[0], 1e-3f);
        }
        // PCM 32-bit
        byte[] pcm32 = new byte[]{0x00, 0x00, 0x00, 0x40}; // +0.5
        try (WavDecoder d = WavDecoder.parse(buildWav(1, 1, 48000, 32, pcm32))) {
            assertEquals(0.5f, d.readAllFrames()[0], 1e-3f);
        }
        // WAVE_FORMAT_EXTENSIBLE (0xFFFE) with PCM subformat (1)
        byte[] ext = buildWavExtensible(1, 1, 48000, 16, new byte[]{0x00, 0x40});
        try (WavDecoder d = WavDecoder.parse(ext)) {
            assertEquals(0.5f, d.readAllFrames()[0], 1e-3f);
        }
    }

    @Test void wavRiffMetadataAndMalformedReject() throws IOException {
        byte[] base = buildWavWithTitle(1, 8000, 16, new byte[]{0, 0, 0, 0}, "TestTitle");
        try (WavDecoder d = WavDecoder.parse(base)) {
            assertEquals("TestTitle", d.metadata().get("title"));
        }
        assertThrows(IOException.class, () -> WavDecoder.parse(new byte[]{1, 2, 3}));
        assertThrows(IOException.class, () -> WavDecoder.parse("NOT_A_WAV_FILE_HEADER".getBytes()));
    }

    @Test void aiffAndAifcDecodingAndSeek() throws IOException {
        byte[] aiff = buildAiff(false, "NONE", 1, 16000, 16, new short[]{0, 16384, -16384}, "MyAiff");
        try (AiffDecoder d = AiffDecoder.parse(aiff)) {
            assertEquals(1, d.channels());
            assertEquals(16000, d.sampleRate());
            assertEquals(3, d.totalFrames());
            assertEquals("MyAiff", d.metadata().get("title"));
            float[] s = d.readAllFrames();
            assertEquals(0.0f, s[0], 1e-3f);
            assertEquals(0.5f, s[1], 1e-3f);
            assertEquals(-0.5f, s[2], 1e-3f);
            d.seekFrames(2);
            float[] tail = new float[1];
            assertEquals(1, d.readFrames(tail, 1));
            assertEquals(-0.5f, tail[0], 1e-3f);
        }
        byte[] aifc = buildAiff(true, "sowt", 1, 44100, 16, new short[]{16384}, null);
        try (AiffDecoder d = AiffDecoder.parse(aifc)) {
            assertEquals(44100, d.sampleRate());
            assertEquals(0.5f, d.readAllFrames()[0], 1e-3f);
        }
        assertThrows(IOException.class, () -> AiffDecoder.parse(new byte[]{0, 1, 2, 3}));
    }

    @Test void id3v2TitleParsing() {
        byte[] payload = "\0PureFX".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("ID3".getBytes());
        out.write(3); out.write(0); out.write(0);
        int tagSize = 10 + payload.length;
        out.write(0); out.write(0); out.write(0); out.write(tagSize);
        out.writeBytes("TIT2".getBytes());
        out.write(0); out.write(0); out.write(0); out.write(payload.length);
        out.write(0); out.write(0);
        out.writeBytes(payload);
        assertEquals("PureFX", Id3MetadataParser.parse(out.toByteArray()).get("title"));
    }

    private static byte[] buildWav(int tag, int ch, int rate, int bits, byte[] data) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes("RIFF".getBytes());
        w32le(o, 36 + data.length);
        o.writeBytes("WAVEfmt ".getBytes());
        w32le(o, 16);
        w16le(o, tag);
        w16le(o, ch);
        w32le(o, rate);
        w32le(o, rate * ch * (bits / 8));
        w16le(o, ch * (bits / 8));
        w16le(o, bits);
        o.writeBytes("data".getBytes());
        w32le(o, data.length);
        o.writeBytes(data);
        return o.toByteArray();
    }

    private static byte[] buildWavExtensible(int subFormat, int ch, int rate, int bits, byte[] data) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes("RIFF".getBytes());
        w32le(o, 60 + data.length);
        o.writeBytes("WAVEfmt ".getBytes());
        w32le(o, 40);
        w16le(o, 0xFFFE);
        w16le(o, ch);
        w32le(o, rate);
        w32le(o, rate * ch * (bits / 8));
        w16le(o, ch * (bits / 8));
        w16le(o, bits);
        w16le(o, 22);
        w16le(o, bits);
        w32le(o, 1);
        w16le(o, subFormat);
        o.writeBytes(new byte[14]);
        o.writeBytes("data".getBytes());
        w32le(o, data.length);
        o.writeBytes(data);
        return o.toByteArray();
    }

    private static byte[] buildWavWithTitle(int ch, int rate, int bits, byte[] data, String title) {
        byte[] t = (title + "\0").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int pad = t.length & 1;
        int listSize = 4 + 8 + t.length + pad;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes("RIFF".getBytes());
        w32le(o, 36 + data.length + 8 + listSize);
        o.writeBytes("WAVEfmt ".getBytes());
        w32le(o, 16);
        w16le(o, 1); w16le(o, ch); w32le(o, rate); w32le(o, rate * ch * 2); w16le(o, ch * 2); w16le(o, bits);
        o.writeBytes("LIST".getBytes());
        w32le(o, listSize);
        o.writeBytes("INFOINAM".getBytes());
        w32le(o, t.length);
        o.writeBytes(t);
        if (pad != 0) o.write(0);
        o.writeBytes("data".getBytes());
        w32le(o, data.length);
        o.writeBytes(data);
        return o.toByteArray();
    }

    private static byte[] buildAiff(boolean aifc, String comp, int ch, int rate, int bits, short[] samples, String name) {
        int commSize = aifc ? 22 : 18;
        int ssndData = samples.length * 2;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.writeBytes("FORM".getBytes());
        w32be(o, 0); // patched below
        o.writeBytes((aifc ? "AIFC" : "AIFF").getBytes());
        o.writeBytes("COMM".getBytes());
        w32be(o, commSize);
        w16be(o, ch);
        w32be(o, samples.length / ch);
        w16be(o, bits);
        writeExtended80(o, rate);
        if (aifc) o.writeBytes(comp.getBytes());
        if (name != null) {
            byte[] nb = name.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            o.writeBytes("NAME".getBytes());
            w32be(o, nb.length);
            o.writeBytes(nb);
            if ((nb.length & 1) != 0) o.write(0);
        }
        o.writeBytes("SSND".getBytes());
        w32be(o, 8 + ssndData);
        w32be(o, 0);
        w32be(o, 0);
        boolean le = "sowt".equals(comp);
        for (short s : samples) {
            if (le) w16le(o, s); else w16be(o, s);
        }
        byte[] bytes = o.toByteArray();
        int body = bytes.length - 8;
        bytes[4] = (byte) (body >>> 24);
        bytes[5] = (byte) (body >>> 16);
        bytes[6] = (byte) (body >>> 8);
        bytes[7] = (byte) body;
        return bytes;
    }

    private static void writeExtended80(ByteArrayOutputStream o, double rate) {
        int e = Math.getExponent(rate);
        long mant = (long) Math.scalb(rate, 63 - e);
        if (mant < 0) { // bit 63 set -> expected for normalized IEEE 80-bit extended
            // Math.round clamps >= Long.MAX_VALUE to 0x7FFFFFFFFFFFFFFF; compute unsigned mantissa explicitly.
        }
        double norm = Math.scalb(rate, -e); // [1.0, 2.0)
        long hi = (long) Math.scalb(norm, 31); // top 32 bits (bit 31 set)
        double rem = Math.scalb(norm, 31) - hi;
        long lo = Math.round(Math.scalb(rem, 32));
        long bits = (hi << 32) | (lo & 0xFFFFFFFFL);
        w16be(o, e + 16383);
        for (int i = 7; i >= 0; i--) o.write((int) (bits >>> (8 * i)) & 0xff);
    }

    private static void w16le(ByteArrayOutputStream o, int v) { o.write(v & 0xff); o.write((v >>> 8) & 0xff); }
    private static void w32le(ByteArrayOutputStream o, int v) {
        o.write(v & 0xff); o.write((v >>> 8) & 0xff); o.write((v >>> 16) & 0xff); o.write((v >>> 24) & 0xff);
    }
    private static void w16be(ByteArrayOutputStream o, int v) { o.write((v >>> 8) & 0xff); o.write(v & 0xff); }
    private static void w32be(ByteArrayOutputStream o, int v) {
        o.write((v >>> 24) & 0xff); o.write((v >>> 16) & 0xff); o.write((v >>> 8) & 0xff); o.write(v & 0xff);
    }
}
