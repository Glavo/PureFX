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

import java.nio.ByteBuffer;
import org.glavo.purefx.internal.media.dsp.AudioMixer;
import org.glavo.purefx.internal.media.dsp.LinearResampler;
import org.glavo.purefx.internal.media.dsp.MasterClock;
import org.glavo.purefx.internal.media.dsp.PureAudioEqualizer;
import org.glavo.purefx.internal.media.dsp.PureAudioSpectrum;
import org.glavo.purefx.internal.media.dsp.YuvConverter;
import org.glavo.purefx.internal.media.system.PureAudioSink;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DspTest {
    @Test void equalizerBoostAndCutAtCenterFrequency() {
        int sr = 48000;
        int frames = 4800;
        double freq = 1000.0;
        float[] input = sine(frames, freq, sr, 0.2f);
        float baselineRms = rms(input);

        PureAudioEqualizer boost = new PureAudioEqualizer();
        boost.setEnabled(true);
        boost.addBand(freq, 200.0, 12.0);
        float[] boosted = input.clone();
        boost.process(boosted, frames, 1, sr);
        double boostDb = 20.0 * Math.log10(rms(boosted, 1200) / baselineRms);
        assertTrue(boostDb > 8.0 && boostDb < 14.0, "Expected ~+12 dB boost, got " + boostDb);

        PureAudioEqualizer cut = new PureAudioEqualizer();
        cut.setEnabled(true);
        cut.addBand(freq, 200.0, -12.0);
        float[] cutBuf = input.clone();
        cut.process(cutBuf, frames, 1, sr);
        double cutDb = 20.0 * Math.log10(rms(cutBuf, 1200) / baselineRms);
        assertTrue(cutDb < -8.0 && cutDb > -14.0, "Expected ~-12 dB cut, got " + cutDb);

        // Off-band 10 kHz should be almost unaffected by a 1 kHz narrow band.
        float[] high = sine(frames, 10000.0, sr, 0.2f);
        float highBase = rms(high, 1200);
        boost.reset();
        boost.process(high, frames, 1, sr);
        double offDb = 20.0 * Math.log10(rms(high, 1200) / highBase);
        assertTrue(Math.abs(offDb) < 1.0, "Expected off-band gain near 0 dB, got " + offDb);
    }

    @Test void spectrumPeakMatchesInputToneAndThreshold() {
        int sr = 48000;
        int bands = 128;
        int fftSize = 256;
        for (double tone : new double[]{1000.0, 4000.0, 8000.0}) {
            float[] signal = sine(fftSize, tone, sr, 0.8f);
            float[] mags = new float[bands];
            float[] phases = new float[bands];
            PureAudioSpectrum.computeSpectrum(signal, fftSize, bands, -60, mags, phases);
            int peakBand = 0;
            for (int i = 1; i < bands; i++) {
                if (mags[i] > mags[peakBand]) peakBand = i;
                assertTrue(mags[i] >= -60.0f && mags[i] <= 0.0f);
            }
            int expectedBand = (int) Math.round(tone * fftSize / sr);
            assertTrue(Math.abs(peakBand - expectedBand) <= 2,
                    "Tone " + tone + " Hz peaked at band " + peakBand + ", expected ~" + expectedBand);
        }
        PureAudioSpectrum sp = new PureAudioSpectrum();
        sp.setEnabled(true);
        sp.setBandCount(64);
        sp.setSensitivityThreshold(-40);
        assertTrue(sp.process(new float[512], 512, 1, sr, 0.2));
        for (float m : sp.getMagnitudes(null)) {
            assertEquals(-40.0f, m, 1e-4f);
        }
    }

    @Test void linearResamplerBalanceAndRate() {
        float[] src = new float[200]; // 100 stereo frames of 1.0
        java.util.Arrays.fill(src, 1.0f);
        float[] left = LinearResampler.processStereo(src, 100, 2, 48000, 48000, 1.0, 1.0f, -1.0f, false);
        assertEquals(1.0f, left[0], 1e-4f);
        assertEquals(0.0f, left[1], 1e-4f);
        float[] muted = LinearResampler.processStereo(src, 100, 2, 48000, 48000, 1.0, 1.0f, 0.0f, true);
        assertEquals(0.0f, muted[0], 1e-4f);
        float[] fast = LinearResampler.processStereo(src, 100, 2, 48000, 48000, 2.0, 1.0f, 0.0f, false);
        assertEquals(50, fast.length / 2);
    }

    @Test void yuvConverterPrimaryColorsHaveOpaqueAlpha() {
        int w = 2, h = 2;
        // BT.601 limited-range white: Y=235, U=128, V=128
        ByteBuffer nv12 = ByteBuffer.allocate(6);
        nv12.put(0, (byte) 235).put(1, (byte) 235).put(2, (byte) 235).put(3, (byte) 235);
        nv12.put(4, (byte) 128).put(5, (byte) 128);
        ByteBuffer bgra = ByteBuffer.allocate(w * h * 4);
        YuvConverter.nv12ToBgra(nv12, w, 4, w, w, h, bgra, false);
        assertEquals((byte) 0xFF, bgra.get(3));
        assertTrue((bgra.get(0) & 0xff) > 240 && (bgra.get(1) & 0xff) > 240 && (bgra.get(2) & 0xff) > 240);

        ByteBuffer y = ByteBuffer.allocate(4).put(0, (byte) 16).put(1, (byte) 16).put(2, (byte) 16).put(3, (byte) 16);
        ByteBuffer u = ByteBuffer.allocate(1).put(0, (byte) 128);
        ByteBuffer v = ByteBuffer.allocate(1).put(0, (byte) 128);
        YuvConverter.i420ToBgra(y, w, u, 1, v, 1, w, h, bgra, true);
        assertEquals(0, bgra.get(0) & 0xff);
        assertEquals(0, bgra.get(1) & 0xff);
        assertEquals(0, bgra.get(2) & 0xff);
        assertEquals((byte) 0xFF, bgra.get(3));
    }

    @Test void masterClockPauseSeekAndRate() throws InterruptedException {
        MasterClock clock = new MasterClock();
        clock.start(1.0, 2.0);
        Thread.sleep(60);
        double t1 = clock.currentTimeSeconds();
        assertTrue(t1 > 1.05, "Clock should advance at 2x rate: " + t1);
        clock.pause();
        double p1 = clock.currentTimeSeconds();
        Thread.sleep(40);
        assertEquals(p1, clock.currentTimeSeconds(), 1e-6);
        clock.seek(3.5);
        assertEquals(3.5, clock.currentTimeSeconds(), 1e-6);
    }

    @Test void audioMixerMultiVoicePanAndPriority() {
        AudioMixer mixer = new AudioMixer(() -> new PureAudioSink.NullAudioSink(AudioMixer.SAMPLE_RATE, 2));
        float[] ones = new float[256];
        java.util.Arrays.fill(ones, 0.4f);
        Object a = new Object();
        mixer.play(a, ones, 256, 1, AudioMixer.SAMPLE_RATE, 1.0, 0.0, 1.0, -1.0, 0, 1);
        float[] out = new float[128 * 2];
        assertEquals(1, mixer.mixInto(out, 128));
        assertEquals(0.4f, out[0], 1e-4f);
        assertEquals(0.0f, out[1], 1e-4f);
        mixer.stopAll();

        // Priority eviction keeps active voices bounded by MAX_VOICES.
        for (int i = 0; i < AudioMixer.MAX_VOICES + 5; i++) {
            mixer.play(new Object(), ones, 256, 1, AudioMixer.SAMPLE_RATE, 0.1, 0.0, 1.0, 0.0, 1, i);
        }
        assertEquals(AudioMixer.MAX_VOICES, mixer.activeVoiceCount());
        mixer.stopAll();
    }

    private static float[] sine(int frames, double freq, int sr, float amp) {
        float[] out = new float[frames];
        for (int i = 0; i < frames; i++) {
            out[i] = (float) (amp * Math.sin(2.0 * Math.PI * freq * i / sr));
        }
        return out;
    }

    private static float rms(float[] buf) { return rms(buf, 0); }

    private static float rms(float[] buf, int start) {
        double sum = 0.0;
        int count = buf.length - start;
        for (int i = start; i < buf.length; i++) sum += buf[i] * buf[i];
        return (float) Math.sqrt(sum / count);
    }
}
