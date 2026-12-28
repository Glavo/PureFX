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

import com.sun.media.jfxmedia.effects.AudioEqualizer;
import com.sun.media.jfxmedia.effects.EqualizerBand;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/// Pure-Java multi-band biquad IIR audio equalizer supporting up to {@link #MAX_NUM_BANDS} bands.
public final class PureAudioEqualizer implements AudioEqualizer {
    private volatile boolean enabled;
    private final List<PureEqualizerBand> bands = new CopyOnWriteArrayList<>();

    @Override
    public boolean getEnabled() {
        return enabled;
    }

    @Override
    public void setEnabled(boolean bEnable) {
        this.enabled = bEnable;
        if (!bEnable) {
            reset();
        }
    }

    @Override
    public EqualizerBand addBand(double centerFrequency, double bandwidth, double gain) {
        if (centerFrequency < 0.0 || bandwidth < 0.0) {
            throw new IllegalArgumentException("centerFrequency and bandwidth must be non-negative");
        }
        if (bands.size() >= MAX_NUM_BANDS) {
            return null;
        }
        for (PureEqualizerBand existing : bands) {
            if (Double.compare(existing.getCenterFrequency(), centerFrequency) == 0) {
                return null;
            }
        }
        PureEqualizerBand band = new PureEqualizerBand(centerFrequency, bandwidth, gain);
        bands.add(band);
        return band;
    }

    @Override
    public boolean removeBand(double centerFrequency) {
        if (centerFrequency < 0.0) {
            throw new IllegalArgumentException("centerFrequency < 0");
        }
        return bands.removeIf(b -> Double.compare(b.getCenterFrequency(), centerFrequency) == 0);
    }

    /// Processes interleaved Float32 samples in place when enabled.
    public void process(float[] interleaved, int frameCount, int channels, double sampleRate) {
        if (!enabled || frameCount <= 0 || channels <= 0 || bands.isEmpty()) {
            return;
        }
        for (PureEqualizerBand band : bands) {
            band.process(interleaved, frameCount, channels, sampleRate);
        }
        for (int i = 0; i < frameCount * channels; i++) {
            float v = interleaved[i];
            if (v > 1.0f)
                interleaved[i] = 1.0f;
            else if (v < -1.0f)
                interleaved[i] = -1.0f;
        }
    }

    /// Clears filter delay lines (call on seek or stop to prevent transients).
    public void reset() {
        for (PureEqualizerBand band : bands) {
            band.resetState();
        }
    }
}
