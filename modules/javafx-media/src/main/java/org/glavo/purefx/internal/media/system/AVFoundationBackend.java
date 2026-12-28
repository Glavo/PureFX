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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.glavo.purefx.internal.media.PureMediaBackend;
import org.glavo.purefx.internal.media.PureMediaDecoder;
import org.glavo.purefx.internal.media.PureMediaSource;
import org.glavo.purefx.internal.media.PureMediaUtils;
import org.glavo.purefx.internal.media.PureVideoBuffer;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.media.system.MediaSystemABI.*;

/// Zero-bundle macOS AVFoundation backend with architecture-aware {@code CMTime} / {@code objc_msgSend_stret} dispatch.
@SuppressWarnings("restricted")
public final class AVFoundationBackend implements PureMediaBackend {
    private static final int K_CV_PIXEL_FORMAT_32BGRA = 0x42475241; // 'BGRA'
    private static final int K_AUDIO_FORMAT_LINEAR_PCM = 0x6C70636D; // 'lpcm'
    private static final int K_CV_PIXEL_BUFFER_LOCK_READ_ONLY = 1;
    private static final int AV_ASSET_READER_STATUS_READING = 1;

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

    private static final Map<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();
    private static final Map<String, MemorySegment> CLASSES = new ConcurrentHashMap<>();

    private static final class Symbols {
        final SymbolLookup lookup;
        final MemorySegment msgSend;
        final MemorySegment msgSendStret;
        final MemorySegment getClass;
        final MemorySegment selRegister;
        final MemorySegment poolPush;
        final MemorySegment poolPop;
        final MemorySegment cfRelease;
        final MemorySegment cmTimeMakeWithSeconds;
        final MemorySegment cmTimeGetSeconds;
        final MemorySegment cmTimeRangeMake;
        final MemorySegment cmSampleGetPts;
        final MemorySegment cmSampleGetImageBuf;
        final MemorySegment cmSampleGetDataBuf;
        final MemorySegment cmBlockGetDataPtr;
        final MemorySegment cvLockBase;
        final MemorySegment cvUnlockBase;
        final MemorySegment cvGetBase;
        final MemorySegment cvGetWidth;
        final MemorySegment cvGetHeight;
        final MemorySegment cvGetBytesPerRow;
        final MemorySegment mediaTypeVideo;
        final MemorySegment mediaTypeAudio;
        final MemorySegment pixelFormatKey;
        final MemorySegment formatIdKey;
        final MemorySegment bitDepthKey;
        final MemorySegment isFloatKey;
        final MemorySegment isNonInterleavedKey;

        Symbols(SymbolLookup lookup) {
            this.lookup = lookup;
            this.msgSend = lookup.find("objc_msgSend").orElse(NULL);
            this.msgSendStret = lookup.find("objc_msgSend_stret").orElse(msgSend);
            this.getClass = lookup.find("objc_getClass").orElse(NULL);
            this.selRegister = lookup.find("sel_registerName").orElse(NULL);
            this.poolPush = lookup.find("objc_autoreleasePoolPush").orElse(NULL);
            this.poolPop = lookup.find("objc_autoreleasePoolPop").orElse(NULL);
            this.cfRelease = lookup.find("CFRelease").orElse(NULL);
            this.cmTimeMakeWithSeconds = lookup.find("CMTimeMakeWithSeconds").orElse(NULL);
            this.cmTimeGetSeconds = lookup.find("CMTimeGetSeconds").orElse(NULL);
            this.cmTimeRangeMake = lookup.find("CMTimeRangeMake").orElse(NULL);
            this.cmSampleGetPts = lookup.find("CMSampleBufferGetPresentationTimeStamp").orElse(NULL);
            this.cmSampleGetImageBuf = lookup.find("CMSampleBufferGetImageBuffer").orElse(NULL);
            this.cmSampleGetDataBuf = lookup.find("CMSampleBufferGetDataBuffer").orElse(NULL);
            this.cmBlockGetDataPtr = lookup.find("CMBlockBufferGetDataPointer").orElse(NULL);
            this.cvLockBase = lookup.find("CVPixelBufferLockBaseAddress").orElse(NULL);
            this.cvUnlockBase = lookup.find("CVPixelBufferUnlockBaseAddress").orElse(NULL);
            this.cvGetBase = lookup.find("CVPixelBufferGetBaseAddress").orElse(NULL);
            this.cvGetWidth = lookup.find("CVPixelBufferGetWidth").orElse(NULL);
            this.cvGetHeight = lookup.find("CVPixelBufferGetHeight").orElse(NULL);
            this.cvGetBytesPerRow = lookup.find("CVPixelBufferGetBytesPerRow").orElse(NULL);
            this.mediaTypeVideo = nsConst(lookup, "AVMediaTypeVideo");
            this.mediaTypeAudio = nsConst(lookup, "AVMediaTypeAudio");
            this.pixelFormatKey = nsConst(lookup, "kCVPixelBufferPixelFormatTypeKey");
            this.formatIdKey = nsConst(lookup, "AVFormatIDKey");
            this.bitDepthKey = nsConst(lookup, "AVLinearPCMBitDepthKey");
            this.isFloatKey = nsConst(lookup, "AVLinearPCMIsFloatKey");
            this.isNonInterleavedKey = nsConst(lookup, "AVLinearPCMIsNonInterleaved");
        }

        private static MemorySegment nsConst(SymbolLookup lookup, String name) {
            return lookup.find(name)
                    .map(addr -> addr.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0))
                    .orElse(NULL);
        }

        boolean complete() {
            return msgSend.address() != 0 && getClass.address() != 0 && selRegister.address() != 0
                    && cmTimeMakeWithSeconds.address() != 0 && cmTimeGetSeconds.address() != 0
                    && cmTimeRangeMake.address() != 0 && cmSampleGetPts.address() != 0
                    && cmSampleGetImageBuf.address() != 0 && cvLockBase.address() != 0;
        }
    }

    private final Symbols sym;

    private AVFoundationBackend(Symbols sym) {
        this.sym = sym;
    }

    public static Optional<PureMediaBackend> create() {
        if (!isMacOS()) {
            return Optional.empty();
        }
        Optional<SymbolLookup> objc = tryLoadLibrary("/usr/lib/libobjc.A.dylib");
        Optional<SymbolLookup> foundation = tryLoadFramework("Foundation");
        Optional<SymbolLookup> coreFoundation = tryLoadFramework("CoreFoundation");
        Optional<SymbolLookup> coreMedia = tryLoadFramework("CoreMedia");
        Optional<SymbolLookup> coreVideo = tryLoadFramework("CoreVideo");
        Optional<SymbolLookup> avFoundation = tryLoadFramework("AVFoundation");
        if (objc.isEmpty() || foundation.isEmpty() || coreFoundation.isEmpty()
                || coreMedia.isEmpty() || coreVideo.isEmpty() || avFoundation.isEmpty()) {
            return Optional.empty();
        }
        SymbolLookup combined = objc.get()
                .or(foundation.get())
                .or(coreFoundation.get())
                .or(coreMedia.get())
                .or(coreVideo.get())
                .or(avFoundation.get());
        Symbols sym = new Symbols(combined);
        if (!sym.complete()) {
            return Optional.empty();
        }
        if (cls(sym, "AVURLAsset").address() == 0 || cls(sym, "AVAssetReader").address() == 0) {
            return Optional.empty();
        }
        return Optional.of(new AVFoundationBackend(sym));
    }

    private static MemorySegment cls(Symbols sym, String name) {
        return CLASSES.computeIfAbsent(name, n -> {
            try (Arena a = Arena.ofConfined()) {
                return (MemorySegment) call("pp", sym.getClass, a.allocateFrom(n));
            }
        });
    }

    private static MemorySegment sel(Symbols sym, String name) {
        return SELECTORS.computeIfAbsent(name, n -> {
            try (Arena a = Arena.ofConfined()) {
                return (MemorySegment) call("pp", sym.selRegister, a.allocateFrom(n));
            }
        });
    }

    private static boolean responds(Symbols sym, MemorySegment receiver, String selector) {
        return receiver.address() != 0
                && (byte) call("bppp", sym.msgSend, receiver, sel(sym, "respondsToSelector:"), sel(sym, selector)) != 0;
    }

    private static MemorySegment nsString(Symbols sym, String text) {
        try (Arena a = Arena.ofConfined()) {
            return (MemorySegment) call("pppp", sym.msgSend, cls(sym, "NSString"),
                    sel(sym, "stringWithUTF8String:"), a.allocateFrom(text));
        }
    }

    private static String javaString(Symbols sym, MemorySegment nsStr) {
        if (nsStr.address() == 0)
            return "";
        MemorySegment cstr = (MemorySegment) call("ppp", sym.msgSend, nsStr, sel(sym, "UTF8String"));
        return readUtf8(cstr);
    }

    private static MemorySegment nsNumberInt(Symbols sym, int value) {
        return (MemorySegment) call("pppi", sym.msgSend, cls(sym, "NSNumber"), sel(sym, "numberWithInt:"), value);
    }

    private static MemorySegment nsNumberBool(Symbols sym, boolean value) {
        return (MemorySegment) call("pppb", sym.msgSend, cls(sym, "NSNumber"), sel(sym, "numberWithBool:"),
                (byte) (value ? 1 : 0));
    }

    /// Dispatches an Objective-C message returning CMTime using {@code objc_msgSend_stret} on x86_64.
    private static MemorySegment callCMTime(Symbols sym, Arena arena, MemorySegment receiver, String selector) {
        String target = objcMessenger(System.getProperty("os.arch"), "Tpp");
        MemorySegment fn = "objc_msgSend_stret".equals(target) ? sym.msgSendStret : sym.msgSend;
        if ("objc_msgSend_stret".equals(target)) {
            MemorySegment out = arena.allocate(CM_TIME_LAYOUT);
            call("vppp", fn, out, receiver, sel(sym, selector));
            return out;
        }
        return (MemorySegment) call("Tpp", fn, arena, receiver, sel(sym, selector));
    }

    @Override
    public String id() {
        return "avfoundation";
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
            return new AssetReaderSession(sym, source);
        } catch (IOException e) {
            throw new MediaException(e.getMessage(), e, MediaError.ERROR_LOCATOR_UNSUPPORTED_MEDIA_FORMAT);
        }
    }

    @Override
    public Map<String, Object> parseMetadata(PureMediaSource source) {
        try (AssetReaderSession session = new AssetReaderSession(sym, source)) {
            return session.metadata();
        } catch (IOException ignored) {
            return Map.of();
        }
    }

    private static final class AssetReaderSession implements PureMediaDecoder {
        private final Symbols sym;
        private final Object lock = new Object();
        private final MemorySegment asset;
        private final MemorySegment videoTrackObj;
        private final MemorySegment audioTrackObj;
        private final double durationSeconds;
        private final int videoWidth;
        private final int videoHeight;
        private final float videoFrameRate;
        private final int audioSampleRate = 48000;
        private final int audioChannels = 2;
        private final List<Track> tracks = new ArrayList<>();
        private final Map<String, Object> metadata = new HashMap<>();
        private PureVideoBuffer.Pool videoPool;

        private MemorySegment reader = NULL;
        private MemorySegment videoOutput = NULL;
        private MemorySegment audioOutput = NULL;
        private volatile boolean closed;

        AssetReaderSession(Symbols sym, PureMediaSource source) throws IOException {
            this.sym = sym;
            MemorySegment pool = (MemorySegment) call("p", sym.poolPush);
            try (Arena a = Arena.ofConfined()) {
                MemorySegment nsUrl = source.isLocalFile()
                        ? (MemorySegment) call("pppp", sym.msgSend, cls(sym, "NSURL"), sel(sym, "fileURLWithPath:"),
                                nsString(sym, source.toPath().toAbsolutePath().toString()))
                        : (MemorySegment) call("pppp", sym.msgSend, cls(sym, "NSURL"), sel(sym, "URLWithString:"),
                                nsString(sym, source.uri().toString()));
                if (nsUrl.address() == 0) {
                    throw new IOException("Invalid NSURL for " + source.uri());
                }
                MemorySegment created = (MemorySegment) call("ppppp", sym.msgSend, cls(sym, "AVURLAsset"),
                        sel(sym, "URLAssetWithURL:options:"), nsUrl, NULL);
                if (created.address() == 0) {
                    throw new IOException("Failed to create AVURLAsset for " + source.uri());
                }
                this.asset = (MemorySegment) call("ppp", sym.msgSend, created, sel(sym, "retain"));

                MemorySegment durTime = callCMTime(sym, a, asset, "duration");
                double dur = (double) call("dT", sym.cmTimeGetSeconds, durTime);
                this.durationSeconds = Double.isFinite(dur) && dur >= 0.0 ? dur : -1.0;

                MemorySegment vTracks = (MemorySegment) call("pppp", sym.msgSend, asset,
                        sel(sym, "tracksWithMediaType:"), sym.mediaTypeVideo);
                long vCount = vTracks.address() != 0 ? (long) call("lpp", sym.msgSend, vTracks, sel(sym, "count")) : 0;
                if (vCount > 0) {
                    MemorySegment vt = (MemorySegment) call("pppl", sym.msgSend, vTracks, sel(sym, "objectAtIndex:"),
                            0L);
                    this.videoTrackObj = (MemorySegment) call("ppp", sym.msgSend, vt, sel(sym, "retain"));
                    MemorySegment sizeSeg = (MemorySegment) call("Spp", sym.msgSend, a, videoTrackObj,
                            sel(sym, "naturalSize"));
                    this.videoWidth = (int) Math.round(sizeSeg.get(JAVA_DOUBLE, 0));
                    this.videoHeight = (int) Math.round(sizeSeg.get(JAVA_DOUBLE, 8));
                    this.videoFrameRate = (float) call("fpp", sym.msgSend, videoTrackObj, sel(sym, "nominalFrameRate"));
                    if (videoWidth > 0 && videoHeight > 0) {
                        this.videoPool = new PureVideoBuffer.Pool(videoWidth, videoHeight, 4);
                        tracks.add(new VideoTrack(true, 1, "Video Track", Locale.ROOT,
                                Track.Encoding.H264, new VideoResolution(videoWidth, videoHeight),
                                Math.max(0.0f, videoFrameRate), false));
                    }
                } else {
                    this.videoTrackObj = NULL;
                    this.videoWidth = 0;
                    this.videoHeight = 0;
                    this.videoFrameRate = 0.0f;
                }

                MemorySegment aTracks = (MemorySegment) call("pppp", sym.msgSend, asset,
                        sel(sym, "tracksWithMediaType:"), sym.mediaTypeAudio);
                long aCount = aTracks.address() != 0 ? (long) call("lpp", sym.msgSend, aTracks, sel(sym, "count")) : 0;
                if (aCount > 0) {
                    MemorySegment at = (MemorySegment) call("pppl", sym.msgSend, aTracks, sel(sym, "objectAtIndex:"),
                            0L);
                    this.audioTrackObj = (MemorySegment) call("ppp", sym.msgSend, at, sel(sym, "retain"));
                    tracks.add(new AudioTrack(true, 2, "Audio Track", Locale.ROOT,
                            Track.Encoding.AAC, audioChannels, AudioTrack.FRONT_LEFT | AudioTrack.FRONT_RIGHT,
                            audioSampleRate));
                } else {
                    this.audioTrackObj = NULL;
                }

                readCommonMetadata();
                startReaderAt(0.0);
            } finally {
                call("vp", sym.poolPop, pool);
            }
        }

        private void readCommonMetadata() {
            if (!responds(sym, asset, "commonMetadata"))
                return;
            MemorySegment items = (MemorySegment) call("ppp", sym.msgSend, asset, sel(sym, "commonMetadata"));
            if (items.address() == 0)
                return;
            long count = (long) call("lpp", sym.msgSend, items, sel(sym, "count"));
            for (long i = 0; i < count; i++) {
                MemorySegment item = (MemorySegment) call("pppl", sym.msgSend, items, sel(sym, "objectAtIndex:"), i);
                if (!responds(sym, item, "commonKey") || !responds(sym, item, "stringValue"))
                    continue;
                String key = javaString(sym, (MemorySegment) call("ppp", sym.msgSend, item, sel(sym, "commonKey")));
                String val = javaString(sym, (MemorySegment) call("ppp", sym.msgSend, item, sel(sym, "stringValue")));
                if (val.isEmpty())
                    continue;
                switch (key) {
                    case "title" -> metadata.put("title", val);
                    case "artist" -> metadata.put("artist", val);
                    case "albumName" -> metadata.put("album", val);
                    case "creationDate" -> metadata.put("year", val);
                    default -> {
                    }
                }
            }
        }

        private void startReaderAt(double startSeconds) throws IOException {
            releaseReader();
            try (Arena a = Arena.ofConfined()) {
                MemorySegment errPtr = a.allocate(ADDRESS);
                errPtr.set(ADDRESS, 0, NULL);
                MemorySegment newReader = (MemorySegment) call("ppppp", sym.msgSend, cls(sym, "AVAssetReader"),
                        sel(sym, "assetReaderWithAsset:error:"), asset, errPtr);
                if (newReader.address() == 0) {
                    throw new IOException("Cannot create AVAssetReader");
                }
                this.reader = (MemorySegment) call("ppp", sym.msgSend, newReader, sel(sym, "retain"));

                if (startSeconds > 0.0 && durationSeconds > startSeconds) {
                    MemorySegment startTime = (MemorySegment) call("Tdi", sym.cmTimeMakeWithSeconds, a, startSeconds,
                            600);
                    MemorySegment durTime = (MemorySegment) call("Tdi", sym.cmTimeMakeWithSeconds, a,
                            durationSeconds - startSeconds, 600);
                    MemorySegment range = (MemorySegment) call("RTT", sym.cmTimeRangeMake, a, startTime, durTime);
                    call("vppR", sym.msgSend, reader, sel(sym, "setTimeRange:"), range);
                }

                if (videoTrackObj.address() != 0 && videoWidth > 0 && videoHeight > 0) {
                    MemorySegment settings = (MemorySegment) call("ppppp", sym.msgSend, cls(sym, "NSDictionary"),
                            sel(sym, "dictionaryWithObject:forKey:"), nsNumberInt(sym, K_CV_PIXEL_FORMAT_32BGRA),
                            sym.pixelFormatKey);
                    MemorySegment out = (MemorySegment) call("ppppp", sym.msgSend, cls(sym, "AVAssetReaderTrackOutput"),
                            sel(sym, "assetReaderTrackOutputWithTrack:outputSettings:"), videoTrackObj, settings);
                    this.videoOutput = (MemorySegment) call("ppp", sym.msgSend, out, sel(sym, "retain"));
                    call("vppp", sym.msgSend, reader, sel(sym, "addOutput:"), videoOutput);
                }
                if (audioTrackObj.address() != 0) {
                    MemorySegment dict = (MemorySegment) call("ppp", sym.msgSend, cls(sym, "NSMutableDictionary"),
                            sel(sym, "dictionary"));
                    call("vpppp", sym.msgSend, dict, sel(sym, "setObject:forKey:"),
                            nsNumberInt(sym, K_AUDIO_FORMAT_LINEAR_PCM), sym.formatIdKey);
                    call("vpppp", sym.msgSend, dict, sel(sym, "setObject:forKey:"), nsNumberInt(sym, 32),
                            sym.bitDepthKey);
                    call("vpppp", sym.msgSend, dict, sel(sym, "setObject:forKey:"), nsNumberBool(sym, true),
                            sym.isFloatKey);
                    call("vpppp", sym.msgSend, dict, sel(sym, "setObject:forKey:"), nsNumberBool(sym, false),
                            sym.isNonInterleavedKey);
                    MemorySegment out = (MemorySegment) call("ppppp", sym.msgSend, cls(sym, "AVAssetReaderTrackOutput"),
                            sel(sym, "assetReaderTrackOutputWithTrack:outputSettings:"), audioTrackObj, dict);
                    this.audioOutput = (MemorySegment) call("ppp", sym.msgSend, out, sel(sym, "retain"));
                    call("vppp", sym.msgSend, reader, sel(sym, "addOutput:"), audioOutput);
                }
                call("bpp", sym.msgSend, reader, sel(sym, "startReading"));
            }
        }

        private void releaseReader() {
            if (videoOutput.address() != 0) {
                call("vpp", sym.msgSend, videoOutput, sel(sym, "release"));
                videoOutput = NULL;
            }
            if (audioOutput.address() != 0) {
                call("vpp", sym.msgSend, audioOutput, sel(sym, "release"));
                audioOutput = NULL;
            }
            if (reader.address() != 0) {
                call("vpp", sym.msgSend, reader, sel(sym, "cancelReading"));
                call("vpp", sym.msgSend, reader, sel(sym, "release"));
                reader = NULL;
            }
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
            return Map.copyOf(metadata);
        }

        @Override
        public boolean hasVideo() {
            return videoTrackObj.address() != 0 && videoWidth > 0;
        }

        @Override
        public boolean hasAudio() {
            return audioTrackObj.address() != 0;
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
            return videoFrameRate;
        }

        @Override
        public int audioSampleRate() {
            return hasAudio() ? audioSampleRate : 0;
        }

        @Override
        public int audioChannels() {
            return hasAudio() ? audioChannels : 0;
        }

        @Override
        public PureVideoBuffer nextVideoFrame() {
            synchronized (lock) {
                if (closed || videoOutput.address() == 0 || reader.address() == 0)
                    return null;
                MemorySegment pool = (MemorySegment) call("p", sym.poolPush);
                try (Arena a = Arena.ofConfined()) {
                    if ((long) call("lpp", sym.msgSend, reader, sel(sym, "status")) != AV_ASSET_READER_STATUS_READING) {
                        return null;
                    }
                    MemorySegment sample = (MemorySegment) call("ppp", sym.msgSend, videoOutput,
                            sel(sym, "copyNextSampleBuffer"));
                    if (sample.address() == 0)
                        return null;
                    try {
                        MemorySegment ptsTime = (MemorySegment) call("Tp", sym.cmSampleGetPts, a, sample);
                        double pts = Math.max(0.0, (double) call("dT", sym.cmTimeGetSeconds, ptsTime));
                        MemorySegment imgBuf = (MemorySegment) call("pp", sym.cmSampleGetImageBuf, sample);
                        if (imgBuf.address() == 0)
                            return null;
                        call("ipi", sym.cvLockBase, imgBuf, K_CV_PIXEL_BUFFER_LOCK_READ_ONLY);
                        try {
                            long w = (long) call("lp", sym.cvGetWidth, imgBuf);
                            long h = (long) call("lp", sym.cvGetHeight, imgBuf);
                            long stride = (long) call("lp", sym.cvGetBytesPerRow, imgBuf);
                            MemorySegment base = (MemorySegment) call("pp", sym.cvGetBase, imgBuf);
                            if (base.address() == 0 || w <= 0 || h <= 0)
                                return null;
                            PureVideoBuffer frame = videoPool.acquire(pts);
                            java.nio.ByteBuffer dst = frame.writableBuffer();
                            MemorySegment src = base.reinterpret(stride * h);
                            int copyBytes = Math.min((int) stride, videoWidth * 4);
                            for (int y = 0; y < Math.min(h, videoHeight); y++) {
                                MemorySegment dstSeg = MemorySegment.ofBuffer(dst).asSlice((long) y * videoWidth * 4L,
                                        copyBytes);
                                dstSeg.copyFrom(src.asSlice(y * stride, copyBytes));
                            }
                            return frame;
                        } finally {
                            call("ipi", sym.cvUnlockBase, imgBuf, K_CV_PIXEL_BUFFER_LOCK_READ_ONLY);
                        }
                    } finally {
                        call("vp", sym.cfRelease, sample);
                    }
                } finally {
                    call("vp", sym.poolPop, pool);
                }
            }
        }

        @Override
        public AudioChunk nextAudioPcm() {
            synchronized (lock) {
                if (closed || audioOutput.address() == 0 || reader.address() == 0)
                    return null;
                MemorySegment pool = (MemorySegment) call("p", sym.poolPush);
                try (Arena a = Arena.ofConfined()) {
                    if ((long) call("lpp", sym.msgSend, reader, sel(sym, "status")) != AV_ASSET_READER_STATUS_READING) {
                        return null;
                    }
                    MemorySegment sample = (MemorySegment) call("ppp", sym.msgSend, audioOutput,
                            sel(sym, "copyNextSampleBuffer"));
                    if (sample.address() == 0)
                        return null;
                    try {
                        MemorySegment ptsTime = (MemorySegment) call("Tp", sym.cmSampleGetPts, a, sample);
                        double pts = Math.max(0.0, (double) call("dT", sym.cmTimeGetSeconds, ptsTime));
                        MemorySegment block = (MemorySegment) call("pp", sym.cmSampleGetDataBuf, sample);
                        if (block.address() == 0)
                            return null;
                        MemorySegment lenOut = a.allocate(JAVA_LONG);
                        MemorySegment dataOut = a.allocate(ADDRESS);
                        if ((int) call("iplppp", sym.cmBlockGetDataPtr, block, 0L, lenOut, NULL, dataOut) != 0) {
                            return null;
                        }
                        long byteLen = lenOut.get(JAVA_LONG, 0);
                        int floatCount = (int) (byteLen / 4);
                        int frames = floatCount / audioChannels;
                        if (frames <= 0)
                            return null;
                        float[] pcm = new float[frames * audioChannels];
                        MemorySegment src = dataOut.get(ADDRESS, 0).reinterpret((long) pcm.length * 4L);
                        MemorySegment.copy(src, JAVA_FLOAT, 0, pcm, 0, pcm.length);
                        return new AudioChunk(pcm, frames, audioChannels, audioSampleRate, pts);
                    } finally {
                        call("vp", sym.cfRelease, sample);
                    }
                } finally {
                    call("vp", sym.poolPop, pool);
                }
            }
        }

        @Override
        public void seek(double seconds) throws IOException {
            synchronized (lock) {
                if (closed)
                    return;
                MemorySegment pool = (MemorySegment) call("p", sym.poolPush);
                try {
                    startReaderAt(Math.max(0.0, seconds));
                } finally {
                    call("vp", sym.poolPop, pool);
                }
            }
        }

        @Override
        public void close() {
            synchronized (lock) {
                if (closed)
                    return;
                closed = true;
                MemorySegment pool = (MemorySegment) call("p", sym.poolPush);
                try {
                    releaseReader();
                    if (videoPool != null) {
                        videoPool.close();
                        videoPool = null;
                    }
                    if (videoTrackObj.address() != 0)
                        call("vpp", sym.msgSend, videoTrackObj, sel(sym, "release"));
                    if (audioTrackObj.address() != 0)
                        call("vpp", sym.msgSend, audioTrackObj, sel(sym, "release"));
                    if (asset.address() != 0)
                        call("vpp", sym.msgSend, asset, sel(sym, "release"));
                } finally {
                    call("vp", sym.poolPop, pool);
                }
            }
        }
    }
}
