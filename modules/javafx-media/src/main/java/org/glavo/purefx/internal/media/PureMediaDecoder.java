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

package org.glavo.purefx.internal.media;

import com.sun.media.jfxmedia.track.Track;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/// Pull-based decoding session producing BGRA_PRE video frames and interleaved Float32 audio PCM.
public interface PureMediaDecoder extends AutoCloseable {
    /// Decoded interleaved Float32 PCM block.
    record AudioChunk(float[] samples, int frameCount, int channels, int sampleRate, double ptsSeconds) {}

    /// Media duration in seconds, or negative / {@link Double#POSITIVE_INFINITY} if unknown or live.
    double durationSeconds();

    /// Discovered media tracks.
    List<Track> tracks();

    /// Extracted metadata map (title, artist, album, year, etc.).
    default Map<String, Object> metadata() {
        return Map.of();
    }

    /// True if the media contains a video stream.
    boolean hasVideo();

    /// True if the media contains an audio stream.
    boolean hasAudio();

    /// Video width in pixels, or 0 if no video stream is present.
    int videoWidth();

    /// Video height in pixels, or 0 if no video stream is present.
    int videoHeight();

    /// Encoded video frame rate in frames per second, or 0 if unknown.
    float videoFrameRate();

    /// Audio sample rate in Hz, or 0 if no audio stream is present.
    int audioSampleRate();

    /// Audio channel count, or 0 if no audio stream is present.
    int audioChannels();

    /// Returns the next video frame (caller owns one hold and must call {@code releaseFrame()}), or {@code null} on EOS.
    PureVideoBuffer nextVideoFrame() throws IOException;

    /// Returns the next interleaved Float32 PCM chunk, or {@code null} on EOS.
    AudioChunk nextAudioPcm() throws IOException;

    /// Seeks the decoding session to {@code seconds}.
    void seek(double seconds) throws IOException;

    /// Releases all decoder resources.
    @Override
    void close();
}
