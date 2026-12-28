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

import com.sun.media.jfxmedia.MediaError;
import com.sun.media.jfxmedia.MediaException;
import com.sun.media.jfxmedia.track.AudioTrack;
import com.sun.media.jfxmedia.track.Track;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.glavo.purefx.internal.media.PureMediaBackend;
import org.glavo.purefx.internal.media.PureMediaBackendProvider;
import org.glavo.purefx.internal.media.PureMediaDecoder;
import org.glavo.purefx.internal.media.PureMediaSource;
import org.glavo.purefx.internal.media.PureMediaUtils;
import org.glavo.purefx.internal.media.PureVideoBuffer;

/// Pure-Java built-in backend for uncompressed WAV and AIFF/AIFC audio streams.
public final class WavAiffBackendProvider implements PureMediaBackendProvider {
    private static final List<String> TYPES = List.of(
            PureMediaUtils.CONTENT_TYPE_WAV,
            "audio/wav",
            PureMediaUtils.CONTENT_TYPE_AIFF,
            "audio/aiff");

    @Override
    public String id() {
        return "wav";
    }

    @Override
    public Optional<PureMediaBackend> create() {
        return Optional.of(new Backend());
    }

    private static final class Backend implements PureMediaBackend {
        @Override
        public String id() {
            return "wav";
        }

        @Override
        public List<String> supportedContentTypes() {
            return TYPES;
        }

        @Override
        public boolean supportsContentType(String contentType) {
            return TYPES.contains(contentType.toLowerCase(Locale.ROOT));
        }

        @Override
        public boolean supportsProtocol(String protocol) {
            return switch (protocol.toLowerCase(Locale.ROOT)) {
                case "file", "jar", "jrt", "resource", "http", "https" -> true;
                default -> false;
            };
        }

        @Override
        public PureMediaDecoder openDecoder(PureMediaSource source) throws MediaException {
            try {
                byte[] bytes = source.readAllBytes();
                String type = source.contentType().toLowerCase(Locale.ROOT);
                if (type.contains("aiff")) {
                    return new AiffSession(AiffDecoder.parse(bytes));
                }
                if (type.contains("wav")) {
                    return new WavSession(WavDecoder.parse(bytes));
                }
                if (bytes.length >= 12 && bytes[0] == 'F' && bytes[1] == 'O' && bytes[2] == 'R' && bytes[3] == 'M') {
                    return new AiffSession(AiffDecoder.parse(bytes));
                }
                return new WavSession(WavDecoder.parse(bytes));
            } catch (IOException e) {
                throw new MediaException(e.getMessage(), e, MediaError.ERROR_LOCATOR_UNSUPPORTED_MEDIA_FORMAT);
            }
        }

        @Override
        public Map<String, Object> parseMetadata(PureMediaSource source) {
            try {
                byte[] bytes = source.readAllBytes();
                if (source.contentType().toLowerCase(Locale.ROOT).contains("aiff")) {
                    try (AiffDecoder decoder = AiffDecoder.parse(bytes)) {
                        return decoder.metadata();
                    }
                }
                if (source.contentType().toLowerCase(Locale.ROOT).contains("wav")) {
                    try (WavDecoder decoder = WavDecoder.parse(bytes)) {
                        return decoder.metadata();
                    }
                }
                if (source.contentType().toLowerCase(Locale.ROOT).contains("mpeg")
                        || source.contentType().toLowerCase(Locale.ROOT).contains("mp3")) {
                    return Id3MetadataParser.parse(bytes);
                }
            } catch (IOException ignored) {
            }
            return Map.of();
        }
    }

    private static final class WavSession implements PureMediaDecoder {
        private static final int CHUNK_FRAMES = 1024;
        private final WavDecoder decoder;
        private final Track track;
        private float[] scratch;
        private long framesEmitted;

        WavSession(WavDecoder decoder) {
            this.decoder = decoder;
            int mask = decoder.channels() == 1 ? AudioTrack.FRONT_CENTER
                    : (AudioTrack.FRONT_LEFT | AudioTrack.FRONT_RIGHT);
            this.track = new AudioTrack(true, 1, "Audio Track", Locale.getDefault(),
                    Track.Encoding.PCM, decoder.channels(), mask, decoder.sampleRate());
            this.scratch = new float[CHUNK_FRAMES * decoder.channels()];
        }

        @Override
        public double durationSeconds() {
            return decoder.durationSeconds();
        }

        @Override
        public List<Track> tracks() {
            return List.of(track);
        }

        @Override
        public Map<String, Object> metadata() {
            return decoder.metadata();
        }

        @Override
        public boolean hasVideo() {
            return false;
        }

        @Override
        public boolean hasAudio() {
            return true;
        }

        @Override
        public int videoWidth() {
            return 0;
        }

        @Override
        public int videoHeight() {
            return 0;
        }

        @Override
        public float videoFrameRate() {
            return 0;
        }

        @Override
        public int audioSampleRate() {
            return decoder.sampleRate();
        }

        @Override
        public int audioChannels() {
            return decoder.channels();
        }

        @Override
        public PureVideoBuffer nextVideoFrame() {
            return null;
        }

        @Override
        public synchronized AudioChunk nextAudioPcm() {
            double pts = (double) framesEmitted / decoder.sampleRate();
            int read = decoder.readFrames(scratch, CHUNK_FRAMES);
            if (read <= 0) {
                return null;
            }
            framesEmitted += read;
            float[] copy = java.util.Arrays.copyOf(scratch, read * decoder.channels());
            return new AudioChunk(copy, read, decoder.channels(), decoder.sampleRate(), pts);
        }

        @Override
        public synchronized void seek(double seconds) {
            decoder.seekSeconds(seconds);
            framesEmitted = decoder.framePosition();
        }

        @Override
        public void close() {
            decoder.close();
        }
    }

    private static final class AiffSession implements PureMediaDecoder {
        private static final int CHUNK_FRAMES = 1024;
        private final AiffDecoder decoder;
        private final Track track;
        private final float[] scratch;
        private long framesEmitted;

        AiffSession(AiffDecoder decoder) {
            this.decoder = decoder;
            int mask = decoder.channels() == 1 ? AudioTrack.FRONT_CENTER
                    : (AudioTrack.FRONT_LEFT | AudioTrack.FRONT_RIGHT);
            this.track = new AudioTrack(true, 1, "Audio Track", Locale.getDefault(),
                    Track.Encoding.PCM, decoder.channels(), mask, decoder.sampleRate());
            this.scratch = new float[CHUNK_FRAMES * decoder.channels()];
        }

        @Override
        public double durationSeconds() {
            return decoder.durationSeconds();
        }

        @Override
        public List<Track> tracks() {
            return List.of(track);
        }

        @Override
        public Map<String, Object> metadata() {
            return decoder.metadata();
        }

        @Override
        public boolean hasVideo() {
            return false;
        }

        @Override
        public boolean hasAudio() {
            return true;
        }

        @Override
        public int videoWidth() {
            return 0;
        }

        @Override
        public int videoHeight() {
            return 0;
        }

        @Override
        public float videoFrameRate() {
            return 0;
        }

        @Override
        public int audioSampleRate() {
            return decoder.sampleRate();
        }

        @Override
        public int audioChannels() {
            return decoder.channels();
        }

        @Override
        public PureVideoBuffer nextVideoFrame() {
            return null;
        }

        @Override
        public synchronized AudioChunk nextAudioPcm() {
            double pts = (double) framesEmitted / decoder.sampleRate();
            int read = decoder.readFrames(scratch, CHUNK_FRAMES);
            if (read <= 0) {
                return null;
            }
            framesEmitted += read;
            float[] copy = java.util.Arrays.copyOf(scratch, read * decoder.channels());
            return new AudioChunk(copy, read, decoder.channels(), decoder.sampleRate(), pts);
        }

        @Override
        public synchronized void seek(double seconds) {
            decoder.seekSeconds(seconds);
            framesEmitted = (long) Math.floor(Math.max(0.0, seconds) * decoder.sampleRate());
        }

        @Override
        public void close() {
            decoder.close();
        }
    }
}
