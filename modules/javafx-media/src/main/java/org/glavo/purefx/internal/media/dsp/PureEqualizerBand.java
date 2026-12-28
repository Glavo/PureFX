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

import com.sun.media.jfxmedia.effects.EqualizerBand;

/// Single peaking EQ biquad IIR band using the Robert Bristow-Johnson cookbook formula.
public final class PureEqualizerBand implements EqualizerBand {
    private volatile double centerFrequency;
    private volatile double bandwidth;
    private volatile double gain;

    private double b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0;
    private double[] x1 = new double[2];
    private double[] x2 = new double[2];
    private double[] y1 = new double[2];
    private double[] y2 = new double[2];
    private double coeffSampleRate = -1.0;
    private double coeffCenter = -1.0;
    private double coeffBandwidth = -1.0;
    private double coeffGain = Double.NaN;

    public PureEqualizerBand(double centerFrequency, double bandwidth, double gain) {
        if (centerFrequency <= 0.0 || bandwidth <= 0.0) {
            throw new IllegalArgumentException("centerFrequency and bandwidth must be > 0");
        }
        this.centerFrequency = centerFrequency;
        this.bandwidth = bandwidth;
        this.gain = Math.clamp(gain, MIN_GAIN, MAX_GAIN);
    }

    @Override
    public double getCenterFrequency() {
        return centerFrequency;
    }

    @Override
    public void setCenterFrequency(double centerFrequency) {
        if (centerFrequency <= 0.0) {
            throw new IllegalArgumentException("centerFrequency <= 0");
        }
        this.centerFrequency = centerFrequency;
    }

    @Override
    public double getBandwidth() {
        return bandwidth;
    }

    @Override
    public void setBandwidth(double bandwidth) {
        if (bandwidth <= 0.0) {
            throw new IllegalArgumentException("bandwidth <= 0");
        }
        this.bandwidth = bandwidth;
    }

    @Override
    public double getGain() {
        return gain;
    }

    @Override
    public void setGain(double gain) {
        if (gain < MIN_GAIN || gain > MAX_GAIN) {
            throw new IllegalArgumentException("gain out of range [" + MIN_GAIN + ", " + MAX_GAIN + "]: " + gain);
        }
        this.gain = gain;
    }

    void resetState() {
        for (int i = 0; i < x1.length; i++) {
            x1[i] = 0.0;
            x2[i] = 0.0;
            y1[i] = 0.0;
            y2[i] = 0.0;
        }
    }

    void updateCoefficients(double sampleRate) {
        double fc = centerFrequency;
        double bw = bandwidth;
        double g = gain;
        if (sampleRate == coeffSampleRate && fc == coeffCenter && bw == coeffBandwidth && g == coeffGain) {
            return;
        }
        coeffSampleRate = sampleRate;
        coeffCenter = fc;
        coeffBandwidth = bw;
        coeffGain = g;

        if (sampleRate <= 0.0 || fc >= sampleRate * 0.499 || Math.abs(g) < 1e-6) {
            b0 = 1.0;
            b1 = 0.0;
            b2 = 0.0;
            a1 = 0.0;
            a2 = 0.0;
            return;
        }
        double a = Math.pow(10.0, g / 40.0);
        double w0 = 2.0 * Math.PI * fc / sampleRate;
        double cosW0 = Math.cos(w0);
        double sinW0 = Math.sin(w0);
        double q = Math.max(0.05, fc / bw);
        double alpha = sinW0 / (2.0 * q);
        double a0 = 1.0 + alpha / a;
        b0 = (1.0 + alpha * a) / a0;
        b1 = (-2.0 * cosW0) / a0;
        b2 = (1.0 - alpha * a) / a0;
        a1 = (-2.0 * cosW0) / a0;
        a2 = (1.0 - alpha / a) / a0;
    }

    void process(float[] interleaved, int frameCount, int channels, double sampleRate) {
        updateCoefficients(sampleRate);
        if (Math.abs(coeffGain) < 1e-6 || coeffCenter >= sampleRate * 0.499) {
            return;
        }
        if (x1.length < channels) {
            x1 = new double[channels];
            x2 = new double[channels];
            y1 = new double[channels];
            y2 = new double[channels];
        }
        int idx = 0;
        for (int f = 0; f < frameCount; f++) {
            for (int c = 0; c < channels; c++) {
                double x = interleaved[idx];
                double y = b0 * x + b1 * x1[c] + b2 * x2[c] - a1 * y1[c] - a2 * y2[c];
                x2[c] = x1[c];
                x1[c] = x;
                y2[c] = y1[c];
                y1[c] = y;
                interleaved[idx++] = (float) y;
            }
        }
    }
}
