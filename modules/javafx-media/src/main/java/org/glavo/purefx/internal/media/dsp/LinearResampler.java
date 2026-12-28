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

/// Linear resampler converting arbitrary channel counts and playback rates to stereo Float32 PCM.
public final class LinearResampler {
    private LinearResampler() {}

    /// Resamples interleaved PCM from {@code srcRate}/{@code srcChannels} to stereo {@code dstRate},
    /// applying {@code rate}, {@code volume}, {@code balance}, and {@code mute}.
    public static float[] processStereo(float[] src, int srcFrames, int srcChannels, int srcRate,
                                        int dstRate, double rate, float volume, float balance, boolean mute) {
        if (srcFrames <= 0 || srcChannels <= 0 || srcRate <= 0 || dstRate <= 0) {
            return new float[0];
        }
        double effectiveRate = Math.clamp(rate, 0.0, 8.0);
        if (effectiveRate <= 1e-6) {
            return new float[0];
        }
        double step = (srcRate / (double) dstRate) * effectiveRate;
        int outFrames = Math.max(1, (int) Math.ceil(srcFrames / step));
        float[] out = new float[outFrames * 2];
        if (mute || volume <= 0.0f) {
            return out;
        }
        float leftGain = volume * (balance > 0.0f ? 1.0f - balance : 1.0f);
        float rightGain = volume * (balance < 0.0f ? 1.0f + balance : 1.0f);
        double pos = 0.0;
        for (int f = 0; f < outFrames; f++, pos += step) {
            int i0 = Math.min((int) pos, srcFrames - 1);
            int i1 = Math.min(i0 + 1, srcFrames - 1);
            float frac = (float) (pos - i0);
            float l0 = src[i0 * srcChannels];
            float r0 = srcChannels > 1 ? src[i0 * srcChannels + 1] : l0;
            float l1 = src[i1 * srcChannels];
            float r1 = srcChannels > 1 ? src[i1 * srcChannels + 1] : l1;
            out[f * 2] = (l0 + (l1 - l0) * frac) * leftGain;
            out[f * 2 + 1] = (r0 + (r1 - r0) * frac) * rightGain;
        }
        return out;
    }

    /// Resamples interleaved PCM preserving channel count (used by AudioClip.resample).
    public static float[] resample(float[] src, int srcFrames, int channels, int srcRate, int dstRate) {
        if (srcFrames <= 0 || channels <= 0 || srcRate <= 0 || dstRate <= 0) {
            return new float[0];
        }
        if (srcRate == dstRate) {
            return java.util.Arrays.copyOf(src, srcFrames * channels);
        }
        double step = srcRate / (double) dstRate;
        int dstFrames = Math.max(1, (int) Math.round(srcFrames * (dstRate / (double) srcRate)));
        float[] out = new float[dstFrames * channels];
        for (int f = 0; f < dstFrames; f++) {
            double pos = f * step;
            int i0 = Math.min((int) pos, srcFrames - 1);
            int i1 = Math.min(i0 + 1, srcFrames - 1);
            float frac = (float) (pos - i0);
            for (int c = 0; c < channels; c++) {
                float s0 = src[i0 * channels + c];
                float s1 = src[i1 * channels + c];
                out[f * channels + c] = s0 + (s1 - s0) * frac;
            }
        }
        return out;
    }
}
