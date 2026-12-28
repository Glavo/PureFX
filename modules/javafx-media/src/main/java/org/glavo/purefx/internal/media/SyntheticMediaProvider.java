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

import com.sun.media.jfxmedia.MediaException;
import com.sun.media.jfxmedia.track.AudioTrack;
import com.sun.media.jfxmedia.track.Track;
import com.sun.media.jfxmedia.track.VideoResolution;
import com.sun.media.jfxmedia.track.VideoTrack;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/// Deterministic synthetic audio/video backend for headless CI and smoke verification.
/// Example URI: {@code synthetic://test?width=64&height=48&fps=30&duration=2.0&freq=440&pattern=moving&color=ff0000}.
public final class SyntheticMediaProvider implements PureMediaBackendProvider {
    public static final String CONTENT_TYPE = "application/x-purefx-synthetic";

    @Override
    public String id() {
        return "synthetic";
    }

    @Override
    public Optional<PureMediaBackend> create() {
        return Optional.of(new Backend());
    }

    private static final class Backend implements PureMediaBackend {
        @Override
        public String id() {
            return "synthetic";
        }

        @Override
        public List<String> supportedContentTypes() {
            return List.of(CONTENT_TYPE);
        }

        @Override
        public boolean supportsContentType(String type) {
            return CONTENT_TYPE.equals(type);
        }

        @Override
        public boolean supportsProtocol(String protocol) {
            return "synthetic".equalsIgnoreCase(protocol);
        }

        @Override
        public boolean isVirtualProtocol(String protocol) {
            return "synthetic".equalsIgnoreCase(protocol);
        }

        @Override
        public String probeVirtualContentType(URI uri) {
            return CONTENT_TYPE;
        }

        @Override
        public PureMediaDecoder openDecoder(PureMediaSource source) throws MediaException {
            return new Session(parseQuery(source.uri()));
        }

        @Override
        public Map<String, Object> parseMetadata(PureMediaSource source) {
            return Map.of("title", "Synthetic Test Media");
        }
    }

    private static Map<String, String> parseQuery(URI uri) {
        Map<String, String> map = new HashMap<>();
        String query = uri.getRawQuery();
        if (query == null || query.isEmpty()) {
            return map;
        }
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(pair.substring(0, eq).toLowerCase(Locale.ROOT), pair.substring(eq + 1));
            }
        }
        return map;
    }

    private static final class Session implements PureMediaDecoder {
        private static final int AUDIO_CHUNK = 1024;
        private final int width;
        private final int height;
        private final float fps;
        private final double duration;
        private final int sampleRate;
        private final int channels;
        private final double frequency;
        private final float amplitude;
        private final boolean hasVideo;
        private final boolean hasAudio;
        private final String pattern;
        private final int baseColor;
        private final List<Track> tracks;
        private final PureVideoBuffer.Pool pool;

        private long videoFrameIndex;
        private long audioFrameIndex;
        private final long totalVideoFrames;
        private final long totalAudioFrames;

        Session(Map<String, String> params) {
            this.width = intParam(params, "width", 64);
            this.height = intParam(params, "height", 48);
            this.fps = (float) doubleParam(params, "fps", 30.0);
            this.duration = doubleParam(params, "duration", 2.0);
            this.sampleRate = intParam(params, "samplerate", 48000);
            this.channels = Math.clamp(intParam(params, "channels", 2), 1, 2);
            this.frequency = doubleParam(params, "freq", 440.0);
            this.amplitude = (float) doubleParam(params, "amplitude", 0.5);
            this.hasVideo = !params.getOrDefault("video", "true").equalsIgnoreCase("false");
            this.hasAudio = !params.getOrDefault("audio", "true").equalsIgnoreCase("false");
            this.pattern = params.getOrDefault("pattern", "solid").toLowerCase(Locale.ROOT);
            this.baseColor = parseColor(params.getOrDefault("color", "00ff00"));
            this.totalVideoFrames = hasVideo ? Math.max(1, (long) Math.ceil(duration * fps)) : 0;
            this.totalAudioFrames = hasAudio ? Math.max(1, (long) Math.ceil(duration * sampleRate)) : 0;

            List<Track> list = new ArrayList<>();
            if (hasVideo) {
                list.add(new VideoTrack(true, 1, "Synthetic Video", Locale.ROOT,
                        Track.Encoding.CUSTOM, new VideoResolution(width, height), fps, false));
            }
            if (hasAudio) {
                int mask = channels == 1 ? AudioTrack.FRONT_CENTER : (AudioTrack.FRONT_LEFT | AudioTrack.FRONT_RIGHT);
                list.add(new AudioTrack(true, 2, "Synthetic Audio", Locale.ROOT,
                        Track.Encoding.PCM, channels, mask, sampleRate));
            }
            this.tracks = List.copyOf(list);
            this.pool = hasVideo ? new PureVideoBuffer.Pool(width, height, 4) : null;
        }

        @Override
        public double durationSeconds() {
            return duration;
        }

        @Override
        public List<Track> tracks() {
            return tracks;
        }

        @Override
        public Map<String, Object> metadata() {
            return Map.of("title", "Synthetic Test Media");
        }

        @Override
        public boolean hasVideo() {
            return hasVideo;
        }

        @Override
        public boolean hasAudio() {
            return hasAudio;
        }

        @Override
        public int videoWidth() {
            return hasVideo ? width : 0;
        }

        @Override
        public int videoHeight() {
            return hasVideo ? height : 0;
        }

        @Override
        public float videoFrameRate() {
            return hasVideo ? fps : 0.0f;
        }

        @Override
        public int audioSampleRate() {
            return hasAudio ? sampleRate : 0;
        }

        @Override
        public int audioChannels() {
            return hasAudio ? channels : 0;
        }

        @Override
        public synchronized PureVideoBuffer nextVideoFrame() {
            if (!hasVideo || videoFrameIndex >= totalVideoFrames) {
                return null;
            }
            double pts = videoFrameIndex / (double) fps;
            PureVideoBuffer frame = pool.acquire(pts);
            ByteBuffer buf = frame.writableBuffer();
            renderPattern(buf, videoFrameIndex, pts);
            videoFrameIndex++;
            return frame;
        }

        private void renderPattern(ByteBuffer buf, long frameIdx, double pts) {
            int r = (baseColor >>> 16) & 0xff;
            int g = (baseColor >>> 8) & 0xff;
            int b = baseColor & 0xff;
            switch (pattern) {
                case "bars" -> {
                    int[] colors = {
                        0xFFFFFFFF, 0xFFFFFF00, 0xFF00FFFF, 0xFF00FF00,
                        0xFFFF00FF, 0xFFFF0000, 0xFF0000FF, 0xFF000000
                    };
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            int argb = colors[Math.min(7, (x * 8) / width)];
                            buf.put((byte) (argb & 0xff));
                            buf.put((byte) ((argb >>> 8) & 0xff));
                            buf.put((byte) ((argb >>> 16) & 0xff));
                            buf.put((byte) 0xff);
                        }
                    }
                }
                case "moving" -> {
                    // Deterministic color gradient changing with PTS so seek & playback verification are exact.
                    int phase = (int) Math.round(pts * 100.0) & 0xff;
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            buf.put((byte) phase);
                            buf.put((byte) g);
                            buf.put((byte) r);
                            buf.put((byte) 0xff);
                        }
                    }
                }
                default -> {
                    for (int i = 0; i < width * height; i++) {
                        buf.put((byte) b);
                        buf.put((byte) g);
                        buf.put((byte) r);
                        buf.put((byte) 0xff);
                    }
                }
            }
        }

        @Override
        public synchronized AudioChunk nextAudioPcm() {
            if (!hasAudio || audioFrameIndex >= totalAudioFrames) {
                return null;
            }
            int count = (int) Math.min(AUDIO_CHUNK, totalAudioFrames - audioFrameIndex);
            double pts = (double) audioFrameIndex / sampleRate;
            float[] pcm = new float[count * channels];
            for (int f = 0; f < count; f++) {
                double t = (audioFrameIndex + f) / (double) sampleRate;
                float s = (float) (amplitude * Math.sin(2.0 * Math.PI * frequency * t));
                for (int c = 0; c < channels; c++) {
                    pcm[f * channels + c] = s;
                }
            }
            audioFrameIndex += count;
            return new AudioChunk(pcm, count, channels, sampleRate, pts);
        }

        @Override
        public synchronized void seek(double seconds) {
            double clamped = Math.clamp(seconds, 0.0, duration);
            if (hasVideo) {
                videoFrameIndex = Math.min(totalVideoFrames, Math.max(0, Math.round(clamped * fps)));
            }
            if (hasAudio) {
                audioFrameIndex = Math.min(totalAudioFrames, Math.max(0, Math.round(clamped * sampleRate)));
            }
        }

        @Override
        public void close() {
            if (pool != null) {
                pool.close();
            }
        }

        private static int intParam(Map<String, String> params, String key, int def) {
            String v = params.get(key);
            return v == null ? def : Integer.parseInt(v);
        }

        private static double doubleParam(Map<String, String> params, String key, double def) {
            String v = params.get(key);
            return v == null ? def : Double.parseDouble(v);
        }

        private static int parseColor(String hex) {
            String clean = hex.startsWith("#") ? hex.substring(1) : hex;
            return Integer.parseInt(clean, 16) & 0xFFFFFF;
        }
    }
}
