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

package org.glavo.purefx.internal.media.system;

import java.util.Locale;
import java.util.Optional;

/// Blocking interleaved Float32 audio output sink with graceful {@link NullAudioSink} fallback.
public interface PureAudioSink extends AutoCloseable {
    /// Writes {@code frameCount} interleaved Float32 frames starting at {@code offset}.
    void write(float[] interleaved, int offset, int frameCount);

    /// Estimated hardware buffer latency in seconds.
    double latencySeconds();

    /// Pauses output draining when playback pauses.
    default void pause() {}

    /// Resumes output draining after pause.
    default void resume() {}

    /// Discards queued audio samples (called on seek or stop).
    default void flush() {}

    /// True if this sink discards samples without hardware output.
    default boolean isNullSink() {
        return false;
    }

    @Override
    void close();

    /// Opens the best available platform sink honoring {@code -Dpurefx.media.audio}.
    static PureAudioSink open(int sampleRate, int channels) {
        String requested = System.getProperty("purefx.media.audio", "auto").strip().toLowerCase(Locale.ROOT);
        if ("null".equals(requested) || "none".equals(requested)) {
            return new NullAudioSink(sampleRate, channels);
        }
        if (("auto".equals(requested) || "web".equals(requested))
                && "web".equalsIgnoreCase(System.getProperty("glass.platform", "").strip()))
            return new WebAudioSink(sampleRate, channels);
        try {
            if (MediaSystemABI.isWindows()) {
                if ("auto".equals(requested) || "wasapi".equals(requested)) {
                    Optional<PureAudioSink> wasapi = Win32AudioSink.openWasapi(sampleRate, channels);
                    if (wasapi.isPresent())
                        return wasapi.get();
                    if ("wasapi".equals(requested))
                        return new NullAudioSink(sampleRate, channels);
                }
                if ("auto".equals(requested) || "waveout".equals(requested)) {
                    Optional<PureAudioSink> waveOut = Win32AudioSink.openWaveOut(sampleRate, channels);
                    if (waveOut.isPresent())
                        return waveOut.get();
                }
            } else if (MediaSystemABI.isMacOS()) {
                if ("auto".equals(requested) || "audioqueue".equals(requested)) {
                    Optional<PureAudioSink> aq = MacOSAudioSink.open(sampleRate, channels);
                    if (aq.isPresent())
                        return aq.get();
                }
            } else {
                Optional<PureAudioSink> xdg = XDGAudioSink.open(requested, sampleRate, channels);
                if (xdg.isPresent())
                    return xdg.get();
            }
        } catch (RuntimeException | LinkageError unavailable) {
            System.getLogger("javafx.media").log(System.Logger.Level.DEBUG,
                    "Audio sink unavailable (" + requested + "), using NullAudioSink", unavailable);
        }
        return new NullAudioSink(sampleRate, channels);
    }

    /// Silent sink used in headless mode or when no audio device is accessible.
    final class NullAudioSink implements PureAudioSink {
        private final int sampleRate;
        private final int channels;

        public NullAudioSink(int sampleRate, int channels) {
            this.sampleRate = Math.max(1, sampleRate);
            this.channels = Math.max(1, channels);
        }

        @Override
        public void write(float[] interleaved, int offset, int frameCount) {
            // Pace lightly to avoid busy-spinning audio decoder threads when no hardware sink exists.
            if (frameCount <= 0) {
                return;
            }
            long millis = Math.max(1L, (frameCount * 1000L) / sampleRate);
            try {
                Thread.sleep(Math.min(millis, 25L));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public double latencySeconds() {
            return 0.0;
        }

        @Override
        public boolean isNullSink() {
            return true;
        }

        @Override
        public void close() {}
    }
}
