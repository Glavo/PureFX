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

import com.sun.media.jfxmedia.effects.AudioSpectrum;
import java.util.Arrays;

/// Pure-Java Hann-windowed radix-2 FFT audio spectrum analyzer.
public final class PureAudioSpectrum implements AudioSpectrum {
    private static final int DEFAULT_BAND_COUNT = 128;
    private static final double DEFAULT_INTERVAL = 0.1;
    private static final int DEFAULT_THRESHOLD = -60;

    private volatile boolean enabled;
    private volatile int bandCount = DEFAULT_BAND_COUNT;
    private volatile double interval = DEFAULT_INTERVAL;
    private volatile int threshold = DEFAULT_THRESHOLD;

    private final Object lock = new Object();
    private float[] magnitudes = createInitialMagnitudes(DEFAULT_BAND_COUNT, DEFAULT_THRESHOLD);
    private float[] phases = new float[DEFAULT_BAND_COUNT];
    private float[] ring = new float[2048];
    private int ringCount;
    private int ringSampleRate = 48000;
    private double lastEmitTime = -1.0;

    private static float[] createInitialMagnitudes(int count, int threshold) {
        float[] arr = new float[count];
        Arrays.fill(arr, (float) threshold);
        return arr;
    }

    @Override
    public boolean getEnabled() {
        return enabled;
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public int getBandCount() {
        return bandCount;
    }

    @Override
    public void setBandCount(int bands) {
        int clamped = Math.max(0, bands);
        synchronized (lock) {
            this.bandCount = clamped;
            this.magnitudes = createInitialMagnitudes(clamped, threshold);
            this.phases = new float[clamped];
        }
    }

    @Override
    public double getInterval() {
        return interval;
    }

    @Override
    public void setInterval(double interval) {
        if (interval > 0.0) {
            this.interval = interval;
        }
    }

    @Override
    public int getSensitivityThreshold() {
        return threshold;
    }

    @Override
    public void setSensitivityThreshold(int threshold) {
        this.threshold = Math.min(0, threshold);
    }

    @Override
    public float[] getMagnitudes(float[] out) {
        synchronized (lock) {
            float[] dst = (out != null && out.length >= magnitudes.length) ? out : new float[magnitudes.length];
            System.arraycopy(magnitudes, 0, dst, 0, magnitudes.length);
            return dst;
        }
    }

    @Override
    public float[] getPhases(float[] out) {
        synchronized (lock) {
            float[] dst = (out != null && out.length >= phases.length) ? out : new float[phases.length];
            System.arraycopy(phases, 0, dst, 0, phases.length);
            return dst;
        }
    }

    /// Resets accumulated samples and event throttling (call on seek or stop).
    public void reset() {
        synchronized (lock) {
            Arrays.fill(ring, 0.0f);
            ringCount = 0;
            lastEmitTime = -1.0;
            Arrays.fill(magnitudes, (float) threshold);
            Arrays.fill(phases, 0.0f);
        }
    }

    /// Feeds interleaved PCM samples and returns {@code true} when a new spectrum snapshot is ready.
    public boolean process(float[] interleaved, int frameCount, int channels, int sampleRate, double ptsSeconds) {
        if (!enabled || frameCount <= 0 || channels <= 0 || bandCount <= 0) {
            return false;
        }
        synchronized (lock) {
            if (sampleRate > 0) {
                ringSampleRate = sampleRate;
            }
            int fftSize = fftSizeFor(bandCount);
            if (ring.length != fftSize) {
                ring = new float[fftSize];
                ringCount = 0;
            }
            for (int f = 0; f < frameCount; f++) {
                float mono = 0.0f;
                int base = f * channels;
                for (int c = 0; c < channels; c++) {
                    mono += interleaved[base + c];
                }
                mono /= channels;
                if (ringCount < fftSize) {
                    ring[ringCount++] = mono;
                } else {
                    System.arraycopy(ring, 1, ring, 0, fftSize - 1);
                    ring[fftSize - 1] = mono;
                }
            }
            if (ringCount < Math.min(fftSize, 256)) {
                return false;
            }
            if (lastEmitTime >= 0.0 && (ptsSeconds - lastEmitTime) < interval) {
                return false;
            }
            lastEmitTime = ptsSeconds;
            computeSpectrum(ring, fftSize, bandCount, threshold, magnitudes, phases);
            return true;
        }
    }

    public int fftSize() {
        return fftSizeFor(bandCount);
    }

    public int sampleRate() {
        return ringSampleRate;
    }

    private static int fftSizeFor(int bands) {
        int needed = Math.max(256, bands * 2);
        int size = Integer.highestOneBit(needed);
        return size < needed ? size << 1 : size;
    }

    /// Runs a Hann-windowed radix-2 Cooley-Tukey FFT and populates magnitudes (dB) and phases (radians).
    public static void computeSpectrum(float[] monoSamples, int fftSize, int bandCount, int thresholdDb,
                                       float[] outMagnitudes, float[] outPhases) {
        double[] re = new double[fftSize];
        double[] im = new double[fftSize];
        double denom = fftSize > 1 ? (fftSize - 1) : 1.0;
        double windowSum = 0.0;
        for (int i = 0; i < fftSize; i++) {
            double w = 0.5 * (1.0 - Math.cos(2.0 * Math.PI * i / denom));
            re[i] = (i < monoSamples.length ? monoSamples[i] : 0.0) * w;
            windowSum += w;
        }
        fft(re, im);

        int half = fftSize / 2;
        double norm = windowSum > 0.0 ? windowSum * 0.5 : 1.0;
        for (int band = 0; band < bandCount; band++) {
            int start = (int) ((long) band * half / bandCount);
            int end = (int) ((long) (band + 1) * half / bandCount);
            if (end <= start) {
                end = Math.min(half, start + 1);
            }
            double peakMag = 0.0;
            double peakPhase = 0.0;
            for (int bin = start; bin < end; bin++) {
                double mag = Math.hypot(re[bin], im[bin]) / norm;
                if (mag > peakMag) {
                    peakMag = mag;
                    peakPhase = Math.atan2(im[bin], re[bin]);
                }
            }
            double db = peakMag > 1e-12 ? 20.0 * Math.log10(peakMag) : thresholdDb;
            outMagnitudes[band] = (float) Math.clamp(db, thresholdDb, 0.0);
            outPhases[band] = peakMag > 1e-12 ? (float) peakPhase : 0.0f;
        }
    }

    /// In-place iterative radix-2 Cooley-Tukey FFT.
    public static void fft(double[] re, double[] im) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                double tr = re[i];
                re[i] = re[j];
                re[j] = tr;
                double ti = im[i];
                im[i] = im[j];
                im[j] = ti;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2.0 * Math.PI / len;
            double wLenRe = Math.cos(ang);
            double wLenIm = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double wRe = 1.0;
                double wIm = 0.0;
                int half = len >> 1;
                for (int j = 0; j < half; j++) {
                    double uRe = re[i + j];
                    double uIm = im[i + j];
                    double vRe = re[i + j + half] * wRe - im[i + j + half] * wIm;
                    double vIm = re[i + j + half] * wIm + im[i + j + half] * wRe;
                    re[i + j] = uRe + vRe;
                    im[i + j] = uIm + vIm;
                    re[i + j + half] = uRe - vRe;
                    im[i + j + half] = uIm - vIm;
                    double nextRe = wRe * wLenRe - wIm * wLenIm;
                    wIm = wRe * wLenIm + wIm * wLenRe;
                    wRe = nextRe;
                }
            }
        }
    }
}
