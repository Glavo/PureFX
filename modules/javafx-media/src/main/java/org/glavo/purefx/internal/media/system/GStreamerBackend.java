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

import com.sun.media.jfxmedia.MediaError;
import com.sun.media.jfxmedia.MediaException;
import com.sun.media.jfxmedia.track.AudioTrack;
import com.sun.media.jfxmedia.track.Track;
import com.sun.media.jfxmedia.track.VideoResolution;
import com.sun.media.jfxmedia.track.VideoTrack;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.purefx.internal.media.PureMediaBackend;
import org.glavo.purefx.internal.media.PureMediaDecoder;
import org.glavo.purefx.internal.media.PureMediaSource;
import org.glavo.purefx.internal.media.PureMediaUtils;
import org.glavo.purefx.internal.media.PureVideoBuffer;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.media.system.MediaSystemABI.*;

/// Zero-bundle Linux/FreeBSD system GStreamer 1.0 backend pulling via {@code appsink} (no GLib/GTK main loop).
@SuppressWarnings("restricted")
public final class GStreamerBackend implements PureMediaBackend {
    private static final int GST_STATE_NULL = 1;
    private static final int GST_STATE_PAUSED = 3;
    private static final int GST_FORMAT_TIME = 3;
    private static final int GST_SEEK_FLAG_FLUSH = 1;
    private static final int GST_SEEK_FLAG_KEY_UNIT = 4;
    private static final int GST_MAP_READ = 1;
    private static final int GST_MESSAGE_EOS = 1 << 0;
    private static final int GST_MESSAGE_ERROR = 1 << 1;

    private static final List<String> CONTENT_TYPES = List.of(
            PureMediaUtils.CONTENT_TYPE_MP4,
            PureMediaUtils.CONTENT_TYPE_M4A,
            PureMediaUtils.CONTENT_TYPE_M4V,
            PureMediaUtils.CONTENT_TYPE_MPA,
            PureMediaUtils.CONTENT_TYPE_MP3,
            PureMediaUtils.CONTENT_TYPE_WAV,
            PureMediaUtils.CONTENT_TYPE_AIFF,
            PureMediaUtils.CONTENT_TYPE_M3U8,
            PureMediaUtils.CONTENT_TYPE_M3U);

    private static final AtomicBoolean GST_INITIALIZED = new AtomicBoolean();

    private static final class Symbols {
        final MemorySegment initCheck;
        final MemorySegment elementFactoryMake;
        final MemorySegment parseBin;
        final MemorySegment binGetByName;
        final MemorySegment setState;
        final MemorySegment getState;
        final MemorySegment queryDuration;
        final MemorySegment seekSimple;
        final MemorySegment getBus;
        final MemorySegment busPopFiltered;
        final MemorySegment messageUnref;
        final MemorySegment objectUnref;
        final MemorySegment tryPullSample;
        final MemorySegment tryPullPreroll;
        final MemorySegment sampleGetBuffer;
        final MemorySegment sampleGetCaps;
        final MemorySegment sampleUnref;
        final MemorySegment bufferMap;
        final MemorySegment bufferUnmap;
        final MemorySegment capsGetStructure;
        final MemorySegment structGetInt;
        final MemorySegment gObjectSet;
        final MemorySegment gErrorFree;

        Symbols(SymbolLookup gst, SymbolLookup app, SymbolLookup gobj, SymbolLookup glib) {
            this.initCheck = gst.find("gst_init_check").orElse(NULL);
            this.elementFactoryMake = gst.find("gst_element_factory_make").orElse(NULL);
            this.parseBin = gst.find("gst_parse_bin_from_description").orElse(NULL);
            this.binGetByName = gst.find("gst_bin_get_by_name").orElse(NULL);
            this.setState = gst.find("gst_element_set_state").orElse(NULL);
            this.getState = gst.find("gst_element_get_state").orElse(NULL);
            this.queryDuration = gst.find("gst_element_query_duration").orElse(NULL);
            this.seekSimple = gst.find("gst_element_seek_simple").orElse(NULL);
            this.getBus = gst.find("gst_element_get_bus").orElse(NULL);
            this.busPopFiltered = gst.find("gst_bus_pop_filtered").orElse(NULL);
            this.messageUnref = gst.find("gst_mini_object_unref").orElse(NULL);
            this.objectUnref = gst.find("gst_object_unref").orElse(NULL);
            this.tryPullSample = app.find("gst_app_sink_try_pull_sample").orElse(NULL);
            this.tryPullPreroll = app.find("gst_app_sink_try_pull_preroll").orElse(NULL);
            this.sampleGetBuffer = gst.find("gst_sample_get_buffer").orElse(NULL);
            this.sampleGetCaps = gst.find("gst_sample_get_caps").orElse(NULL);
            this.sampleUnref = gst.find("gst_mini_object_unref").orElse(NULL);
            this.bufferMap = gst.find("gst_buffer_map").orElse(NULL);
            this.bufferUnmap = gst.find("gst_buffer_unmap").orElse(NULL);
            this.capsGetStructure = gst.find("gst_caps_get_structure").orElse(NULL);
            this.structGetInt = gst.find("gst_structure_get_int").orElse(NULL);
            this.gObjectSet = gobj.find("g_object_set").orElse(NULL);
            this.gErrorFree = glib.find("g_error_free").orElse(NULL);
        }

        boolean complete() {
            return initCheck.address() != 0 && elementFactoryMake.address() != 0
                    && parseBin.address() != 0 && binGetByName.address() != 0
                    && setState.address() != 0 && getState.address() != 0
                    && queryDuration.address() != 0 && seekSimple.address() != 0
                    && tryPullSample.address() != 0 && sampleGetBuffer.address() != 0
                    && bufferMap.address() != 0 && bufferUnmap.address() != 0
                    && objectUnref.address() != 0 && sampleUnref.address() != 0
                    && gObjectSet.address() != 0;
        }
    }

    private final Symbols sym;

    private GStreamerBackend(Symbols sym) {
        this.sym = sym;
    }

    public static Optional<PureMediaBackend> create() {
        if (!isLinuxOrBSD()) {
            return Optional.empty();
        }
        Optional<SymbolLookup> gst = tryLoadLibrary("libgstreamer-1.0.so.0", "libgstreamer-1.0.so");
        Optional<SymbolLookup> app = tryLoadLibrary("libgstapp-1.0.so.0", "libgstapp-1.0.so");
        Optional<SymbolLookup> gobj = tryLoadLibrary("libgobject-2.0.so.0", "libgobject-2.0.so");
        Optional<SymbolLookup> glib = tryLoadLibrary("libglib-2.0.so.0", "libglib-2.0.so");
        if (gst.isEmpty() || app.isEmpty() || gobj.isEmpty() || glib.isEmpty()) {
            return Optional.empty();
        }
        Symbols sym = new Symbols(gst.get(), app.get(), gobj.get(), glib.get());
        if (!sym.complete()) {
            return Optional.empty();
        }
        if (GST_INITIALIZED.compareAndSet(false, true)) {
            try (Arena a = Arena.ofConfined()) {
                MemorySegment err = a.allocate(ADDRESS);
                err.set(ADDRESS, 0, NULL);
                int ok = (int) call("ippp", sym.initCheck, NULL, NULL, err);
                if (ok == 0) {
                    if (err.get(ADDRESS, 0).address() != 0 && sym.gErrorFree.address() != 0) {
                        call("vp", sym.gErrorFree, err.get(ADDRESS, 0));
                    }
                    GST_INITIALIZED.set(false);
                    return Optional.empty();
                }
            }
        }
        return Optional.of(new GStreamerBackend(sym));
    }

    @Override
    public String id() {
        return "gstreamer";
    }

    @Override
    public List<String> supportedContentTypes() {
        return CONTENT_TYPES;
    }

    @Override
    public boolean supportsContentType(String contentType) {
        return CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean supportsProtocol(String protocol) {
        return switch (protocol.toLowerCase(Locale.ROOT)) {
            case "file", "http", "https" -> true;
            default -> false;
        };
    }

    @Override
    public PureMediaDecoder openDecoder(PureMediaSource source) throws MediaException {
        try {
            return new Session(sym, source);
        } catch (IOException e) {
            throw new MediaException(e.getMessage(), e, MediaError.ERROR_LOCATOR_UNSUPPORTED_MEDIA_FORMAT);
        }
    }

    private static final class Session implements PureMediaDecoder {
        private static final long PULL_TIMEOUT_NS = 50_000_000L; // 50ms
        private final Symbols sym;
        private final MemorySegment pipeline;
        private final MemorySegment videoSink;
        private final MemorySegment audioSink;
        private final MemorySegment bus;
        private final double durationSeconds;
        private int videoWidth;
        private int videoHeight;
        private int audioSampleRate = 48000;
        private int audioChannels = 2;
        private boolean hasVideo;
        private boolean hasAudio;
        private final List<Track> tracks = new ArrayList<>();
        private PureVideoBuffer.Pool videoPool;
        private PureVideoBuffer prerollVideo;
        private AudioChunk prerollAudio;
        private volatile boolean closed;

        Session(Symbols sym, PureMediaSource source) throws IOException {
            this.sym = sym;
            try (Arena a = Arena.ofConfined()) {
                this.pipeline = (MemorySegment) call("ppp", sym.elementFactoryMake,
                        a.allocateFrom("playbin"), a.allocateFrom("purefx-playbin"));
                if (pipeline.address() == 0) {
                    throw new IOException("GStreamer playbin plugin unavailable");
                }
                MemorySegment vBin = (MemorySegment) call("ppip", sym.parseBin,
                        a.allocateFrom(
                                "videoconvert ! video/x-raw,format=BGRA ! appsink name=vsink sync=false max-buffers=4 drop=false"),
                        1, NULL);
                MemorySegment aBin = (MemorySegment) call("ppip", sym.parseBin,
                        a.allocateFrom(
                                "audioconvert ! audioresample ! audio/x-raw,format=F32LE ! appsink name=asink sync=false max-buffers=8 drop=false"),
                        1, NULL);
                if (vBin.address() == 0 || aBin.address() == 0) {
                    if (vBin.address() != 0)
                        call("vp", sym.objectUnref, vBin);
                    if (aBin.address() != 0)
                        call("vp", sym.objectUnref, aBin);
                    call("vp", sym.objectUnref, pipeline);
                    throw new IOException("GStreamer base plugins (videoconvert/audioconvert/appsink) unavailable");
                }
                this.videoSink = (MemorySegment) call("ppp", sym.binGetByName, vBin, a.allocateFrom("vsink"));
                this.audioSink = (MemorySegment) call("ppp", sym.binGetByName, aBin, a.allocateFrom("asink"));

                callVariadic("vpppp", 2, sym.gObjectSet, pipeline, a.allocateFrom("video-sink"), vBin, NULL);
                callVariadic("vpppp", 2, sym.gObjectSet, pipeline, a.allocateFrom("audio-sink"), aBin, NULL);
                callVariadic("vpppp", 2, sym.gObjectSet, pipeline, a.allocateFrom("uri"),
                        a.allocateFrom(source.uri().toString()), NULL);

                this.bus = sym.getBus.address() != 0 ? (MemorySegment) call("pp", sym.getBus, pipeline) : NULL;
                call("ipi", sym.setState, pipeline, GST_STATE_PAUSED);

                MemorySegment stateOut = a.allocate(JAVA_INT);
                MemorySegment pendingOut = a.allocate(JAVA_INT);
                call("ipppl", sym.getState, pipeline, stateOut, pendingOut, 5_000_000_000L);

                MemorySegment durOut = a.allocate(JAVA_LONG);
                if ((int) call("ipip", sym.queryDuration, pipeline, GST_FORMAT_TIME, durOut) != 0) {
                    long ns = durOut.get(JAVA_LONG, 0);
                    this.durationSeconds = ns > 0 ? ns / 1_000_000_000.0 : -1.0;
                } else {
                    this.durationSeconds = -1.0;
                }

                // Probe stream presence and dimensions using preroll samples.
                MemorySegment vSample = pullPreroll(videoSink);
                if (vSample.address() != 0) {
                    this.prerollVideo = decodeVideoSample(vSample);
                    this.hasVideo = prerollVideo != null;
                }
                MemorySegment aSample = pullPreroll(audioSink);
                if (aSample.address() != 0) {
                    this.prerollAudio = decodeAudioSample(aSample);
                    this.hasAudio = prerollAudio != null;
                    if (hasAudio) {
                        tracks.add(new AudioTrack(true, 2, "Audio Track", Locale.ROOT,
                                Track.Encoding.AAC, audioChannels,
                                audioChannels == 1 ? AudioTrack.FRONT_CENTER
                                        : (AudioTrack.FRONT_LEFT | AudioTrack.FRONT_RIGHT),
                                audioSampleRate));
                    }
                }
                if (!hasVideo && !hasAudio) {
                    call("ipi", sym.setState, pipeline, GST_STATE_NULL);
                    if (videoSink.address() != 0)
                        call("vp", sym.objectUnref, videoSink);
                    if (audioSink.address() != 0)
                        call("vp", sym.objectUnref, audioSink);
                    if (bus.address() != 0)
                        call("vp", sym.objectUnref, bus);
                    call("vp", sym.objectUnref, pipeline);
                    throw new IOException("GStreamer could not preroll any audio or video streams");
                }
            }
        }

        private MemorySegment pullPreroll(MemorySegment sink) {
            if (sink.address() == 0)
                return NULL;
            MemorySegment fn = sym.tryPullPreroll.address() != 0 ? sym.tryPullPreroll : sym.tryPullSample;
            return (MemorySegment) call("ppl", fn, sink, 250_000_000L);
        }

        private boolean pollBusError() {
            if (bus.address() == 0 || sym.busPopFiltered.address() == 0)
                return false;
            MemorySegment msg = (MemorySegment) call("ppi", sym.busPopFiltered, bus,
                    GST_MESSAGE_ERROR | GST_MESSAGE_EOS);
            if (msg.address() == 0)
                return false;
            call("vp", sym.messageUnref, msg);
            return true;
        }

        @Override
        public double durationSeconds() {
            return durationSeconds;
        }

        @Override
        public List<Track> tracks() {
            return List.copyOf(tracks);
        }

        @Override
        public Map<String, Object> metadata() {
            return Map.of();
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
            return videoWidth;
        }

        @Override
        public int videoHeight() {
            return videoHeight;
        }

        @Override
        public float videoFrameRate() {
            return 0.0f;
        }

        @Override
        public int audioSampleRate() {
            return audioSampleRate;
        }

        @Override
        public int audioChannels() {
            return audioChannels;
        }

        @Override
        public synchronized PureVideoBuffer nextVideoFrame() {
            if (closed || !hasVideo || videoSink.address() == 0)
                return null;
            if (prerollVideo != null) {
                PureVideoBuffer first = prerollVideo;
                prerollVideo = null;
                return first;
            }
            MemorySegment sample = (MemorySegment) call("ppl", sym.tryPullSample, videoSink, PULL_TIMEOUT_NS);
            if (sample.address() == 0) {
                pollBusError();
                return null;
            }
            return decodeVideoSample(sample);
        }

        private PureVideoBuffer decodeVideoSample(MemorySegment sample) {
            try (Arena a = Arena.ofConfined()) {
                MemorySegment caps = (MemorySegment) call("pp", sym.sampleGetCaps, sample);
                if (caps.address() != 0 && sym.capsGetStructure.address() != 0 && sym.structGetInt.address() != 0) {
                    MemorySegment st = (MemorySegment) call("ppi", sym.capsGetStructure, caps, 0);
                    MemorySegment out = a.allocate(JAVA_INT);
                    if ((int) call("ippp", sym.structGetInt, st, a.allocateFrom("width"), out) != 0) {
                        videoWidth = out.get(JAVA_INT, 0);
                    }
                    if ((int) call("ippp", sym.structGetInt, st, a.allocateFrom("height"), out) != 0) {
                        videoHeight = out.get(JAVA_INT, 0);
                    }
                    if (videoPool == null && videoWidth > 0 && videoHeight > 0) {
                        videoPool = new PureVideoBuffer.Pool(videoWidth, videoHeight, 4);
                        tracks.add(new VideoTrack(true, 1, "Video Track", Locale.ROOT,
                                Track.Encoding.H264, new VideoResolution(videoWidth, videoHeight), 0.0f, false));
                    }
                }
                if (videoPool == null)
                    return null;
                MemorySegment buffer = (MemorySegment) call("pp", sym.sampleGetBuffer, sample);
                if (buffer.address() == 0)
                    return null;
                // GstMiniObject (64 bytes) + GstBuffer.pool (8 bytes) => GstBuffer.pts at offset 72 on LP64.
                long ptsNs = buffer.reinterpret(96).get(JAVA_LONG, 72);
                double pts = ptsNs >= 0 ? ptsNs / 1_000_000_000.0 : 0.0;
                MemorySegment mapInfo = a.allocate(128, 8);
                if ((int) call("ippi", sym.bufferMap, buffer, mapInfo, GST_MAP_READ) == 0) {
                    return null;
                }
                try {
                    MemorySegment data = mapInfo.get(ADDRESS, 16); // GstMapInfo.data
                    long size = mapInfo.get(JAVA_LONG, 24); // GstMapInfo.size
                    int expected = videoWidth * videoHeight * 4;
                    if (data.address() == 0 || size < expected)
                        return null;
                    PureVideoBuffer frame = videoPool.acquire(pts);
                    MemorySegment.ofBuffer(frame.writableBuffer()).asSlice(0, expected)
                            .copyFrom(data.reinterpret(size).asSlice(0, expected));
                    return frame;
                } finally {
                    call("vpp", sym.bufferUnmap, buffer, mapInfo);
                }
            } finally {
                call("vp", sym.sampleUnref, sample);
            }
        }

        @Override
        public synchronized AudioChunk nextAudioPcm() {
            if (closed || !hasAudio || audioSink.address() == 0)
                return null;
            if (prerollAudio != null) {
                AudioChunk first = prerollAudio;
                prerollAudio = null;
                return first;
            }
            MemorySegment sample = (MemorySegment) call("ppl", sym.tryPullSample, audioSink, PULL_TIMEOUT_NS);
            if (sample.address() == 0) {
                pollBusError();
                return null;
            }
            return decodeAudioSample(sample);
        }

        private AudioChunk decodeAudioSample(MemorySegment sample) {
            try (Arena a = Arena.ofConfined()) {
                MemorySegment caps = (MemorySegment) call("pp", sym.sampleGetCaps, sample);
                if (caps.address() != 0 && sym.capsGetStructure.address() != 0 && sym.structGetInt.address() != 0) {
                    MemorySegment st = (MemorySegment) call("ppi", sym.capsGetStructure, caps, 0);
                    MemorySegment out = a.allocate(JAVA_INT);
                    if ((int) call("ippp", sym.structGetInt, st, a.allocateFrom("rate"), out) != 0) {
                        audioSampleRate = Math.max(1, out.get(JAVA_INT, 0));
                    }
                    if ((int) call("ippp", sym.structGetInt, st, a.allocateFrom("channels"), out) != 0) {
                        audioChannels = Math.max(1, out.get(JAVA_INT, 0));
                    }
                }
                MemorySegment buffer = (MemorySegment) call("pp", sym.sampleGetBuffer, sample);
                if (buffer.address() == 0)
                    return null;
                long ptsNs = buffer.reinterpret(96).get(JAVA_LONG, 72);
                double pts = ptsNs >= 0 ? ptsNs / 1_000_000_000.0 : 0.0;
                MemorySegment mapInfo = a.allocate(128, 8);
                if ((int) call("ippi", sym.bufferMap, buffer, mapInfo, GST_MAP_READ) == 0) {
                    return null;
                }
                try {
                    MemorySegment data = mapInfo.get(ADDRESS, 16);
                    long size = mapInfo.get(JAVA_LONG, 24);
                    int floatCount = (int) (size / 4);
                    int frames = floatCount / audioChannels;
                    if (frames <= 0)
                        return null;
                    float[] pcm = new float[frames * audioChannels];
                    MemorySegment.copy(data.reinterpret(size), JAVA_FLOAT, 0, pcm, 0, pcm.length);
                    return new AudioChunk(pcm, frames, audioChannels, audioSampleRate, pts);
                } finally {
                    call("vpp", sym.bufferUnmap, buffer, mapInfo);
                }
            } finally {
                call("vp", sym.sampleUnref, sample);
            }
        }

        @Override
        public synchronized void seek(double seconds) {
            if (closed)
                return;
            if (prerollVideo != null) {
                prerollVideo.releaseFrame();
                prerollVideo = null;
            }
            prerollAudio = null;
            long ns = (long) (Math.max(0.0, seconds) * 1_000_000_000.0);
            call("ipiil", sym.seekSimple, pipeline, GST_FORMAT_TIME, GST_SEEK_FLAG_FLUSH | GST_SEEK_FLAG_KEY_UNIT, ns);
        }

        @Override
        public synchronized void close() {
            if (closed)
                return;
            closed = true;
            if (prerollVideo != null) {
                prerollVideo.releaseFrame();
                prerollVideo = null;
            }
            prerollAudio = null;
            call("ipi", sym.setState, pipeline, GST_STATE_NULL);
            if (videoPool != null) {
                videoPool.close();
                videoPool = null;
            }
            if (videoSink.address() != 0)
                call("vp", sym.objectUnref, videoSink);
            if (audioSink.address() != 0)
                call("vp", sym.objectUnref, audioSink);
            if (bus.address() != 0)
                call("vp", sym.objectUnref, bus);
            call("vp", sym.objectUnref, pipeline);
        }
    }
}
