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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.purefx.internal.media.PureMediaBackend;
import org.glavo.purefx.internal.media.PureMediaDecoder;
import org.glavo.purefx.internal.media.PureMediaSource;
import org.glavo.purefx.internal.media.PureMediaUtils;
import org.glavo.purefx.internal.media.PureVideoBuffer;
import org.glavo.purefx.internal.media.dsp.YuvConverter;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.media.system.MediaSystemABI.*;

/// Zero-bundle Windows Media Foundation ({@code IMFSourceReader}) backend over FFM COM.
@SuppressWarnings("restricted")
public final class MediaFoundationBackend implements PureMediaBackend {
    private static final int COINIT_MULTITHREADED = 0;
    private static final int MF_VERSION_WIN7 = 0x00020070;
    private static final int MF_VERSION_VISTA = 0x00010070;
    private static final int MFSTARTUP_LITE = 1;

    private static final int MF_SOURCE_READER_FIRST_VIDEO_STREAM = 0xFFFFFFFC;
    private static final int MF_SOURCE_READER_FIRST_AUDIO_STREAM = 0xFFFFFFFD;
    private static final int MF_SOURCE_READER_MEDIASOURCE = 0xFFFFFFFF;
    private static final int MF_SOURCE_READER_ANY_STREAM = 0xFFFFFFFE;

    private static final int MF_SOURCE_READERF_ERROR = 0x00000001;
    private static final int MF_SOURCE_READERF_ENDOFSTREAM = 0x00000002;
    private static final int MF_SOURCE_READERF_CURRENTMEDIATYPECHANGED = 0x00000020;
    private static final int MF_SOURCE_READERF_STREAMTICK = 0x00000100;

    private static final short VT_UI8 = 21;
    private static final short VT_I8 = 20;
    private static final short VT_LPWSTR = 31;
    private static final short VT_UI4 = 19;

    private static final MemorySegment GUID_NULL = guid("00000000-0000-0000-0000-000000000000");
    private static final MemorySegment MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING = guid(
            "fb394f3d-ccf1-42ee-bbb3-f9b845d5681d");
    private static final MemorySegment MF_PD_DURATION = guid("6c990d33-bb8e-477a-8598-0d5d96fcd88a");
    private static final MemorySegment MF_MT_MAJOR_TYPE = guid("48eba18e-f8c9-4687-bf11-0a74c9f96a8f");
    private static final MemorySegment MF_MT_SUBTYPE = guid("f7e34c9a-42e8-4714-b74b-cb29d72c35e5");
    private static final MemorySegment MF_MT_FRAME_SIZE = guid("1652c33d-d6b2-4012-b834-72030849a37d");
    private static final MemorySegment MF_MT_FRAME_RATE = guid("c459a2e8-3d2c-4e44-b132-fee5156c7bb0");
    private static final MemorySegment MF_MT_DEFAULT_STRIDE = guid("644b4e48-1e02-4516-b0eb-c01ca9d49ac6");
    private static final MemorySegment MF_MT_AUDIO_SAMPLES_PER_SECOND = guid("5faeeae7-0290-4c31-9e8a-c534f68d9dba");
    private static final MemorySegment MF_MT_AUDIO_NUM_CHANNELS = guid("37e48bf5-645e-4c5b-89de-ada9e29b696a");
    private static final MemorySegment MF_MEDIA_TYPE_VIDEO = guid("73646976-0000-0010-8000-00aa00389b71");
    private static final MemorySegment MF_MEDIA_TYPE_AUDIO = guid("73647561-0000-0010-8000-00aa00389b71");
    private static final MemorySegment MF_VIDEO_FORMAT_RGB32 = guid("00000016-0000-0010-8000-00aa00389b71");
    private static final MemorySegment MF_VIDEO_FORMAT_NV12 = guid("3231564e-0000-0010-8000-00aa00389b71");
    private static final MemorySegment MF_AUDIO_FORMAT_FLOAT = guid("00000003-0000-0010-8000-00aa00389b71");
    private static final MemorySegment IID_IPROPERTY_STORE = guid("886d8eeb-8cf2-4446-8d02-cdba1dbdcf99");

    private static final MemorySegment PKEY_TITLE = propertyKey("f29f85e0-4ff9-1068-ab91-08002b27b3d9", 2);
    private static final MemorySegment PKEY_AUTHOR = propertyKey("f29f85e0-4ff9-1068-ab91-08002b27b3d9", 4);
    private static final MemorySegment PKEY_ALBUM = propertyKey("56a3372e-ce9c-11d2-9f0e-006097c686f6", 4);
    private static final MemorySegment PKEY_YEAR = propertyKey("56a3372e-ce9c-11d2-9f0e-006097c686f6", 5);

    private static final List<String> CONTENT_TYPES = List.of(
            PureMediaUtils.CONTENT_TYPE_MP4,
            PureMediaUtils.CONTENT_TYPE_M4A,
            PureMediaUtils.CONTENT_TYPE_M4V,
            PureMediaUtils.CONTENT_TYPE_MPA,
            PureMediaUtils.CONTENT_TYPE_MP3,
            PureMediaUtils.CONTENT_TYPE_WAV);

    private static final AtomicInteger MF_REFS = new AtomicInteger();

    private static final class Symbols {
        final MemorySegment coInit;
        final MemorySegment coUninit;
        final MemorySegment propVariantClear;
        final MemorySegment mfStartup;
        final MemorySegment mfShutdown;
        final MemorySegment mfCreateAttrs;
        final MemorySegment mfCreateMediaType;
        final MemorySegment mfCreateReaderFromUrl;
        final MemorySegment mfCreateReaderFromByteStream;
        final MemorySegment mfCreateByteStreamOnStream;
        final MemorySegment shCreateMemStream;

        Symbols(MemorySegment coInit, MemorySegment coUninit, MemorySegment propVariantClear,
                MemorySegment mfStartup, MemorySegment mfShutdown, MemorySegment mfCreateAttrs,
                MemorySegment mfCreateMediaType, MemorySegment mfCreateReaderFromUrl,
                MemorySegment mfCreateReaderFromByteStream, MemorySegment mfCreateByteStreamOnStream,
                MemorySegment shCreateMemStream) {
            this.coInit = coInit;
            this.coUninit = coUninit;
            this.propVariantClear = propVariantClear;
            this.mfStartup = mfStartup;
            this.mfShutdown = mfShutdown;
            this.mfCreateAttrs = mfCreateAttrs;
            this.mfCreateMediaType = mfCreateMediaType;
            this.mfCreateReaderFromUrl = mfCreateReaderFromUrl;
            this.mfCreateReaderFromByteStream = mfCreateReaderFromByteStream;
            this.mfCreateByteStreamOnStream = mfCreateByteStreamOnStream;
            this.shCreateMemStream = shCreateMemStream;
        }
    }

    private final Symbols sym;

    private MediaFoundationBackend(Symbols sym) {
        this.sym = sym;
    }

    public static Optional<PureMediaBackend> create() {
        if (!isWindows() || !isWindowsABISupported()) {
            return Optional.empty();
        }
        Optional<SymbolLookup> ole32 = tryLoadLibrary("ole32.dll");
        Optional<SymbolLookup> mfplat = tryLoadLibrary("mfplat.dll");
        Optional<SymbolLookup> mfread = tryLoadLibrary("mfreadwrite.dll");
        Optional<SymbolLookup> shlwapi = tryLoadLibrary("shlwapi.dll");
        if (ole32.isEmpty() || mfplat.isEmpty() || mfread.isEmpty()) {
            return Optional.empty();
        }
        Optional<MemorySegment> coInit = ole32.get().find("CoInitializeEx");
        Optional<MemorySegment> coUninit = ole32.get().find("CoUninitialize");
        Optional<MemorySegment> pvClear = ole32.get().find("PropVariantClear");
        Optional<MemorySegment> mfStartup = mfplat.get().find("MFStartup");
        Optional<MemorySegment> mfShutdown = mfplat.get().find("MFShutdown");
        Optional<MemorySegment> mfCreateAttrs = mfplat.get().find("MFCreateAttributes");
        Optional<MemorySegment> mfCreateMediaType = mfplat.get().find("MFCreateMediaType");
        Optional<MemorySegment> mfFromUrl = mfread.get().find("MFCreateSourceReaderFromURL");
        Optional<MemorySegment> mfFromStream = mfread.get().find("MFCreateSourceReaderFromByteStream");
        Optional<MemorySegment> mfByteStreamOnStream = mfplat.get().find("MFCreateMFByteStreamOnStream");
        Optional<MemorySegment> shMemStream = shlwapi.flatMap(l -> l.find("SHCreateMemStream"));
        if (coInit.isEmpty() || coUninit.isEmpty() || pvClear.isEmpty()
                || mfStartup.isEmpty() || mfShutdown.isEmpty() || mfCreateAttrs.isEmpty()
                || mfCreateMediaType.isEmpty() || mfFromUrl.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new MediaFoundationBackend(new Symbols(
                coInit.get(), coUninit.get(), pvClear.get(), mfStartup.get(), mfShutdown.get(),
                mfCreateAttrs.get(), mfCreateMediaType.get(), mfFromUrl.get(),
                mfFromStream.orElse(NULL), mfByteStreamOnStream.orElse(NULL), shMemStream.orElse(NULL))));
    }

    private static MemorySegment propertyKey(String fmtid, int pid) {
        MemorySegment key = Arena.global().allocate(20, 4);
        MemorySegment id = guid(fmtid);
        MemorySegment.copy(id, 0, key, 0, 16);
        key.set(JAVA_INT, 16, pid);
        return key;
    }

    @Override
    public String id() {
        return "mf";
    }

    @Override
    public List<String> supportedContentTypes() {
        return CONTENT_TYPES;
    }

    @Override
    public boolean supportsContentType(String contentType) {
        String lower = contentType.toLowerCase(Locale.ROOT);
        return CONTENT_TYPES.contains(lower) || lower.equals("audio/wav");
    }

    @Override
    public boolean supportsProtocol(String protocol) {
        return switch (protocol.toLowerCase(Locale.ROOT)) {
            case "file", "http", "https" -> true;
            case "jar", "jrt", "resource" -> sym.mfCreateReaderFromByteStream.address() != 0
                    && sym.mfCreateByteStreamOnStream.address() != 0
                    && sym.shCreateMemStream.address() != 0;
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

    @Override
    public Map<String, Object> parseMetadata(PureMediaSource source) {
        try (Session session = new Session(sym, source)) {
            return session.metadata();
        } catch (IOException ignored) {
            return Map.of();
        }
    }

    private static void releaseCom(MemorySegment obj) {
        if (obj != null && obj.address() != 0) {
            callStdcall("ip", comVtable(obj, 2), obj);
        }
    }

    private static final class Session implements PureMediaDecoder {
        private final Symbols sym;
        private final Arena arena = Arena.ofShared();
        private final boolean needCoUninit;
        private final MemorySegment reader;
        private final MemorySegment byteStream;
        private final MemorySegment iStream;
        private final MemorySegment memData;

        private final Object lock = new Object();
        private final Deque<PureVideoBuffer> videoQueue = new ArrayDeque<>();
        private final Deque<AudioChunk> audioQueue = new ArrayDeque<>();
        private boolean videoStreamEos;
        private boolean audioStreamEos;

        private boolean hasVideo;
        private boolean hasAudio;
        private boolean videoIsNv12;
        private int videoWidth;
        private int videoHeight;
        private int videoStride;
        private float videoFrameRate;
        private int audioSampleRate;
        private int audioChannels;
        private double durationSeconds = -1.0;
        private final List<Track> tracks = new ArrayList<>();
        private final Map<String, Object> metadata = new HashMap<>();
        private PureVideoBuffer.Pool videoPool;
        private volatile boolean closed;

        Session(Symbols sym, PureMediaSource source) throws IOException {
            this.sym = sym;
            int hrInit = (int) callStdcall("ipi", sym.coInit, NULL, COINIT_MULTITHREADED);
            this.needCoUninit = (hrInit == 0 || hrInit == 1);
            boolean mfStarted = false;
            MemorySegment attrs = NULL;
            MemorySegment localIStream = NULL;
            MemorySegment localByteStream = NULL;
            MemorySegment localMemData = NULL;
            MemorySegment localReader = NULL;
            try {
                if (MF_REFS.getAndIncrement() == 0) {
                    int hr = (int) callStdcall("iii", sym.mfStartup, MF_VERSION_WIN7, MFSTARTUP_LITE);
                    if (hr < 0) {
                        hr = (int) callStdcall("iii", sym.mfStartup, MF_VERSION_VISTA, MFSTARTUP_LITE);
                    }
                    if (hr < 0) {
                        MF_REFS.decrementAndGet();
                        throw new IOException("MFStartup failed: 0x" + Integer.toHexString(hr));
                    }
                }
                mfStarted = true;

                MemorySegment outPtr = arena.allocate(ADDRESS);
                int hr = (int) callStdcall("ipi", sym.mfCreateAttrs, outPtr, 2);
                if (hr >= 0) {
                    attrs = outPtr.get(ADDRESS, 0);
                    // IMFAttributes::SetUINT32 (vtable index 21)
                    callStdcall("ippi", comVtable(attrs, 21), attrs, MF_SOURCE_READER_ENABLE_VIDEO_PROCESSING, 1);
                }

                outPtr.set(ADDRESS, 0, NULL);
                if (source.isEmbedded()) {
                    byte[] bytes = source.readAllBytes();
                    localMemData = arena.allocate(bytes.length, 8);
                    MemorySegment.copy(bytes, 0, localMemData, JAVA_BYTE, 0, bytes.length);
                    localIStream = (MemorySegment) callStdcall("ppi", sym.shCreateMemStream, localMemData,
                            bytes.length);
                    if (localIStream.address() == 0) {
                        throw new IOException("SHCreateMemStream failed for " + source.uri());
                    }
                    MemorySegment bsPtr = arena.allocate(ADDRESS);
                    hr = (int) callStdcall("ipp", sym.mfCreateByteStreamOnStream, localIStream, bsPtr);
                    if (hr < 0) {
                        throw new IOException("MFCreateMFByteStreamOnStream failed: 0x" + Integer.toHexString(hr));
                    }
                    localByteStream = bsPtr.get(ADDRESS, 0);
                    hr = (int) callStdcall("ippp", sym.mfCreateReaderFromByteStream, localByteStream, attrs, outPtr);
                } else {
                    String url = source.isLocalFile() ? source.toPath().toAbsolutePath().toString()
                            : source.uri().toString();
                    MemorySegment wideUrl = allocateUtf16(arena, url);
                    hr = (int) callStdcall("ippp", sym.mfCreateReaderFromUrl, wideUrl, attrs, outPtr);
                }
                if (hr < 0 || outPtr.get(ADDRESS, 0).address() == 0) {
                    throw new IOException("MFCreateSourceReader failed: 0x" + Integer.toHexString(hr));
                }
                localReader = outPtr.get(ADDRESS, 0);

                this.reader = localReader;
                this.byteStream = localByteStream;
                this.iStream = localIStream;
                this.memData = localMemData;
                localReader = localByteStream = localIStream = NULL;

                configureStreams();
                readDuration();
                readMetadata();
                if (!hasVideo && !hasAudio) {
                    throw new IOException("Media contains no decodable audio or video streams");
                }
            } catch (IOException | RuntimeException e) {
                releaseCom(localReader);
                releaseCom(localByteStream);
                releaseCom(localIStream);
                if (mfStarted && MF_REFS.decrementAndGet() == 0) {
                    callStdcall("i", sym.mfShutdown);
                }
                arena.close();
                if (needCoUninit)
                    callStdcall("v", sym.coUninit);
                throw e;
            } finally {
                releaseCom(attrs);
            }
        }

        private void configureStreams() {
            // Deselect all streams first, then enable first video and first audio.
            callStdcall("ipii", comVtable(reader, 4), reader, MF_SOURCE_READER_ANY_STREAM, 0);

            if (configureVideo()) {
                hasVideo = true;
                videoPool = new PureVideoBuffer.Pool(videoWidth, videoHeight, 4);
                tracks.add(new VideoTrack(true, 1, "Video Track", Locale.ROOT,
                        Track.Encoding.H264, new VideoResolution(videoWidth, videoHeight),
                        videoFrameRate, false));
            }
            if (configureAudio()) {
                hasAudio = true;
                int mask = audioChannels == 1 ? AudioTrack.FRONT_CENTER
                        : (AudioTrack.FRONT_LEFT | AudioTrack.FRONT_RIGHT);
                tracks.add(new AudioTrack(true, 2, "Audio Track", Locale.ROOT,
                        Track.Encoding.AAC, audioChannels, mask, audioSampleRate));
            }
        }

        private boolean configureVideo() {
            if ((int) callStdcall("ipii", comVtable(reader, 4), reader, MF_SOURCE_READER_FIRST_VIDEO_STREAM, 1) < 0) {
                return false;
            }
            MemorySegment type = NULL;
            MemorySegment currentType = NULL;
            try {
                MemorySegment ptr = arena.allocate(ADDRESS);
                if ((int) callStdcall("ip", sym.mfCreateMediaType, ptr) < 0)
                    return false;
                type = ptr.get(ADDRESS, 0);
                // IMFAttributes::SetGUID (vtable index 24)
                callStdcall("ippp", comVtable(type, 24), type, MF_MT_MAJOR_TYPE, MF_MEDIA_TYPE_VIDEO);
                callStdcall("ippp", comVtable(type, 24), type, MF_MT_SUBTYPE, MF_VIDEO_FORMAT_RGB32);
                int hr = (int) callStdcall("ipipp", comVtable(reader, 7), reader, MF_SOURCE_READER_FIRST_VIDEO_STREAM,
                        NULL, type);
                if (hr < 0) {
                    callStdcall("ippp", comVtable(type, 24), type, MF_MT_SUBTYPE, MF_VIDEO_FORMAT_NV12);
                    hr = (int) callStdcall("ipipp", comVtable(reader, 7), reader, MF_SOURCE_READER_FIRST_VIDEO_STREAM,
                            NULL, type);
                    if (hr < 0)
                        return false;
                    videoIsNv12 = true;
                }
                ptr.set(ADDRESS, 0, NULL);
                // IMFSourceReader::GetCurrentMediaType (vtable index 6)
                if ((int) callStdcall("ipip", comVtable(reader, 6), reader, MF_SOURCE_READER_FIRST_VIDEO_STREAM,
                        ptr) < 0) {
                    return false;
                }
                currentType = ptr.get(ADDRESS, 0);
                readVideoType(currentType);
                return videoWidth > 0 && videoHeight > 0;
            } finally {
                releaseCom(currentType);
                releaseCom(type);
            }
        }

        private void readVideoType(MemorySegment type) {
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment val = callArena.allocate(JAVA_LONG);
                // IMFAttributes::GetUINT64 (vtable index 8)
                if ((int) callStdcall("ippp", comVtable(type, 8), type, MF_MT_FRAME_SIZE, val) >= 0) {
                    long packed = val.get(JAVA_LONG, 0);
                    videoWidth = (int) (packed >>> 32);
                    videoHeight = (int) (packed & 0xFFFFFFFFL);
                }
                if ((int) callStdcall("ippp", comVtable(type, 8), type, MF_MT_FRAME_RATE, val) >= 0) {
                    long packed = val.get(JAVA_LONG, 0);
                    int num = (int) (packed >>> 32);
                    int den = (int) (packed & 0xFFFFFFFFL);
                    if (num > 0 && den > 0) {
                        videoFrameRate = (float) num / den;
                    }
                }
                MemorySegment stridePtr = callArena.allocate(JAVA_INT);
                // IMFAttributes::GetUINT32 (vtable index 7)
                if ((int) callStdcall("ippp", comVtable(type, 7), type, MF_MT_DEFAULT_STRIDE, stridePtr) >= 0) {
                    videoStride = stridePtr.get(JAVA_INT, 0);
                } else {
                    videoStride = videoIsNv12 ? videoWidth : videoWidth * 4;
                }
            }
        }

        private boolean configureAudio() {
            if ((int) callStdcall("ipii", comVtable(reader, 4), reader, MF_SOURCE_READER_FIRST_AUDIO_STREAM, 1) < 0) {
                return false;
            }
            MemorySegment type = NULL;
            MemorySegment currentType = NULL;
            try {
                MemorySegment ptr = arena.allocate(ADDRESS);
                if ((int) callStdcall("ip", sym.mfCreateMediaType, ptr) < 0)
                    return false;
                type = ptr.get(ADDRESS, 0);
                callStdcall("ippp", comVtable(type, 24), type, MF_MT_MAJOR_TYPE, MF_MEDIA_TYPE_AUDIO);
                callStdcall("ippp", comVtable(type, 24), type, MF_MT_SUBTYPE, MF_AUDIO_FORMAT_FLOAT);
                int hr = (int) callStdcall("ipipp", comVtable(reader, 7), reader, MF_SOURCE_READER_FIRST_AUDIO_STREAM,
                        NULL, type);
                if (hr < 0)
                    return false;
                ptr.set(ADDRESS, 0, NULL);
                if ((int) callStdcall("ipip", comVtable(reader, 6), reader, MF_SOURCE_READER_FIRST_AUDIO_STREAM,
                        ptr) < 0) {
                    return false;
                }
                currentType = ptr.get(ADDRESS, 0);
                MemorySegment intVal = arena.allocate(JAVA_INT);
                if ((int) callStdcall("ippp", comVtable(currentType, 7), currentType, MF_MT_AUDIO_SAMPLES_PER_SECOND,
                        intVal) >= 0) {
                    audioSampleRate = intVal.get(JAVA_INT, 0);
                }
                if ((int) callStdcall("ippp", comVtable(currentType, 7), currentType, MF_MT_AUDIO_NUM_CHANNELS,
                        intVal) >= 0) {
                    audioChannels = intVal.get(JAVA_INT, 0);
                }
                return audioSampleRate > 0 && audioChannels > 0;
            } finally {
                releaseCom(currentType);
                releaseCom(type);
            }
        }

        private void readDuration() {
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment pv = callArena.allocate(24, 8);
                // IMFSourceReader::GetPresentationAttribute (vtable index 12)
                if ((int) callStdcall("ipipp", comVtable(reader, 12), reader, MF_SOURCE_READER_MEDIASOURCE,
                        MF_PD_DURATION, pv) >= 0) {
                    try {
                        short vt = pv.get(JAVA_SHORT, 0);
                        if (vt == VT_UI8 || vt == VT_I8) {
                            long hundredNs = pv.get(JAVA_LONG, 8);
                            if (hundredNs > 0) {
                                durationSeconds = hundredNs / 10_000_000.0;
                            }
                        }
                    } finally {
                        callStdcall("ip", sym.propVariantClear, pv);
                    }
                }
            }
        }

        private void readMetadata() {
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment storePtr = callArena.allocate(ADDRESS);
                // IMFSourceReader::GetServiceForStream (vtable index 11)
                int hr = (int) callStdcall("ipippp", comVtable(reader, 11), reader,
                        MF_SOURCE_READER_MEDIASOURCE, GUID_NULL, IID_IPROPERTY_STORE, storePtr);
                if (hr < 0 || storePtr.get(ADDRESS, 0).address() == 0) {
                    return;
                }
                MemorySegment store = storePtr.get(ADDRESS, 0);
                try {
                    readStringProp(callArena, store, PKEY_TITLE, "title");
                    readStringProp(callArena, store, PKEY_AUTHOR, "artist");
                    readStringProp(callArena, store, PKEY_ALBUM, "album");
                    readIntProp(callArena, store, PKEY_YEAR, "year");
                } finally {
                    releaseCom(store);
                }
            }
        }

        private void readStringProp(Arena callArena, MemorySegment store, MemorySegment key, String name) {
            MemorySegment pv = callArena.allocate(24, 8);
            // IPropertyStore::GetValue (vtable index 5)
            if ((int) callStdcall("ippp", comVtable(store, 5), store, key, pv) >= 0) {
                try {
                    if (pv.get(JAVA_SHORT, 0) == VT_LPWSTR) {
                        String val = readUtf16(pv.get(ADDRESS, 8));
                        if (!val.isEmpty())
                            metadata.put(name, val);
                    }
                } finally {
                    callStdcall("ip", sym.propVariantClear, pv);
                }
            }
        }

        private void readIntProp(Arena callArena, MemorySegment store, MemorySegment key, String name) {
            MemorySegment pv = callArena.allocate(24, 8);
            if ((int) callStdcall("ippp", comVtable(store, 5), store, key, pv) >= 0) {
                try {
                    if (pv.get(JAVA_SHORT, 0) == VT_UI4) {
                        metadata.put(name, pv.get(JAVA_INT, 8));
                    }
                } finally {
                    callStdcall("ip", sym.propVariantClear, pv);
                }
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
            return videoFrameRate;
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
        public PureVideoBuffer nextVideoFrame() throws IOException {
            synchronized (lock) {
                while (!closed && hasVideo && videoQueue.isEmpty() && !videoStreamEos) {
                    if (!readOneSample(MF_SOURCE_READER_FIRST_VIDEO_STREAM)) {
                        break;
                    }
                }
                return videoQueue.pollFirst();
            }
        }

        @Override
        public AudioChunk nextAudioPcm() throws IOException {
            synchronized (lock) {
                while (!closed && hasAudio && audioQueue.isEmpty() && !audioStreamEos) {
                    if (!readOneSample(MF_SOURCE_READER_FIRST_AUDIO_STREAM)) {
                        break;
                    }
                }
                return audioQueue.pollFirst();
            }
        }

        private boolean readOneSample(int requestedStream) throws IOException {
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment actualIndexPtr = callArena.allocate(JAVA_INT);
                MemorySegment flagsPtr = callArena.allocate(JAVA_INT);
                MemorySegment timestampPtr = callArena.allocate(JAVA_LONG);
                MemorySegment samplePtr = callArena.allocate(ADDRESS);

                // IMFSourceReader::ReadSample (vtable index 9)
                int hr = (int) callStdcall("ipiipppp", comVtable(reader, 9), reader,
                        requestedStream, 0, actualIndexPtr, flagsPtr, timestampPtr, samplePtr);
                if (hr < 0) {
                    markEos(requestedStream);
                    throw new IOException("IMFSourceReader::ReadSample failed: 0x" + Integer.toHexString(hr));
                }
                int flags = flagsPtr.get(JAVA_INT, 0);
                if ((flags & MF_SOURCE_READERF_ERROR) != 0) {
                    markEos(requestedStream);
                    throw new IOException("Media Foundation stream error");
                }
                if ((flags & MF_SOURCE_READERF_CURRENTMEDIATYPECHANGED) != 0
                        && requestedStream == MF_SOURCE_READER_FIRST_VIDEO_STREAM) {
                    MemorySegment ptr = callArena.allocate(ADDRESS);
                    if ((int) callStdcall("ipip", comVtable(reader, 6), reader, MF_SOURCE_READER_FIRST_VIDEO_STREAM,
                            ptr) >= 0) {
                        MemorySegment mt = ptr.get(ADDRESS, 0);
                        try {
                            readVideoType(mt);
                            if (videoWidth > 0 && videoHeight > 0
                                    && (videoPool == null || videoPool.width() != videoWidth
                                            || videoPool.height() != videoHeight)) {
                                if (videoPool != null)
                                    videoPool.close();
                                videoPool = new PureVideoBuffer.Pool(videoWidth, videoHeight, 4);
                            }
                        } finally {
                            releaseCom(mt);
                        }
                    }
                }
                MemorySegment sample = samplePtr.get(ADDRESS, 0);
                if ((flags & MF_SOURCE_READERF_ENDOFSTREAM) != 0 && sample.address() == 0) {
                    markEos(requestedStream);
                    return false;
                }
                if (sample.address() == 0 || (flags & MF_SOURCE_READERF_STREAMTICK) != 0) {
                    if (sample.address() != 0)
                        releaseCom(sample);
                    return true;
                }
                double pts = Math.max(0.0, timestampPtr.get(JAVA_LONG, 0) / 10_000_000.0);
                try {
                    if (requestedStream == MF_SOURCE_READER_FIRST_VIDEO_STREAM) {
                        PureVideoBuffer frame = decodeVideoSample(callArena, sample, pts);
                        if (frame != null)
                            videoQueue.addLast(frame);
                    } else {
                        AudioChunk chunk = decodeAudioSample(callArena, sample, pts);
                        if (chunk != null)
                            audioQueue.addLast(chunk);
                    }
                } finally {
                    releaseCom(sample);
                }
                return true;
            }
        }

        private void markEos(int requestedStream) {
            if (requestedStream == MF_SOURCE_READER_FIRST_VIDEO_STREAM) {
                videoStreamEos = true;
            } else if (requestedStream == MF_SOURCE_READER_FIRST_AUDIO_STREAM) {
                audioStreamEos = true;
            } else {
                videoStreamEos = true;
                audioStreamEos = true;
            }
        }

        private PureVideoBuffer decodeVideoSample(Arena callArena, MemorySegment sample, double pts) {
            MemorySegment bufPtr = callArena.allocate(ADDRESS);
            // IMFSample::ConvertToContiguousBuffer (vtable index 41)
            if ((int) callStdcall("ipp", comVtable(sample, 41), sample, bufPtr) < 0) {
                return null;
            }
            MemorySegment mediaBuf = bufPtr.get(ADDRESS, 0);
            if (mediaBuf.address() == 0)
                return null;
            boolean locked = false;
            try {
                MemorySegment dataPtr = callArena.allocate(ADDRESS);
                MemorySegment maxLenPtr = callArena.allocate(JAVA_INT);
                MemorySegment curLenPtr = callArena.allocate(JAVA_INT);
                // IMFMediaBuffer::Lock (vtable index 3)
                if ((int) callStdcall("ipppp", comVtable(mediaBuf, 3), mediaBuf, dataPtr, maxLenPtr, curLenPtr) < 0) {
                    return null;
                }
                locked = true;
                int curLen = curLenPtr.get(JAVA_INT, 0);
                if (curLen <= 0 || videoWidth <= 0 || videoHeight <= 0)
                    return null;
                MemorySegment src = dataPtr.get(ADDRESS, 0).reinterpret(curLen);
                PureVideoBuffer frame = videoPool.acquire(pts);
                java.nio.ByteBuffer dst = frame.writableBuffer();
                if (videoIsNv12) {
                    int yStride = Math.abs(videoStride) > 0 ? Math.abs(videoStride) : videoWidth;
                    YuvConverter.nv12ToBgra(src.asByteBuffer(), yStride, yStride * videoHeight, yStride,
                            videoWidth, videoHeight, dst, true);
                } else {
                    int dstWidth = videoPool.width();
                    int dstHeight = videoPool.height();
                    int copyW = Math.min(videoWidth, dstWidth);
                    int copyH = Math.min(videoHeight, dstHeight);
                    int srcStride = videoStride != 0 ? videoStride : videoWidth * 4;
                    boolean bottomUp = srcStride < 0;
                    int absStride = Math.abs(srcStride);
                    int dstStride = dstWidth * 4;
                    for (int y = 0; y < copyH; y++) {
                        int srcRow = (bottomUp ? (videoHeight - 1 - y) : y) * absStride;
                        int dstRow = y * dstStride;
                        for (int x = 0; x < copyW; x++) {
                            int sp = srcRow + x * 4;
                            if (sp + 3 >= curLen)
                                break;
                            int dp = dstRow + x * 4;
                            dst.put(dp, src.get(JAVA_BYTE, sp));
                            dst.put(dp + 1, src.get(JAVA_BYTE, sp + 1));
                            dst.put(dp + 2, src.get(JAVA_BYTE, sp + 2));
                            // MFVideoFormat_RGB32 leaves alpha byte undefined/0x00; force opaque 0xFF.
                            dst.put(dp + 3, (byte) 0xFF);
                        }
                    }
                }
                return frame;
            } finally {
                if (locked)
                    callStdcall("ip", comVtable(mediaBuf, 4), mediaBuf);
                releaseCom(mediaBuf);
            }
        }

        private AudioChunk decodeAudioSample(Arena callArena, MemorySegment sample, double pts) {
            MemorySegment bufPtr = callArena.allocate(ADDRESS);
            // IMFSample::ConvertToContiguousBuffer (vtable index 41)
            if ((int) callStdcall("ipp", comVtable(sample, 41), sample, bufPtr) < 0) {
                return null;
            }
            MemorySegment mediaBuf = bufPtr.get(ADDRESS, 0);
            if (mediaBuf.address() == 0)
                return null;
            boolean locked = false;
            try {
                MemorySegment dataPtr = callArena.allocate(ADDRESS);
                MemorySegment maxLenPtr = callArena.allocate(JAVA_INT);
                MemorySegment curLenPtr = callArena.allocate(JAVA_INT);
                if ((int) callStdcall("ipppp", comVtable(mediaBuf, 3), mediaBuf, dataPtr, maxLenPtr, curLenPtr) < 0) {
                    return null;
                }
                locked = true;
                int curLen = curLenPtr.get(JAVA_INT, 0);
                int floatCount = curLen / 4;
                int frames = audioChannels > 0 ? floatCount / audioChannels : 0;
                if (frames <= 0)
                    return null;
                float[] samples = new float[frames * audioChannels];
                MemorySegment src = dataPtr.get(ADDRESS, 0).reinterpret((long) samples.length * 4L);
                MemorySegment.copy(src, JAVA_FLOAT, 0, samples, 0, samples.length);
                return new AudioChunk(samples, frames, audioChannels, audioSampleRate, pts);
            } finally {
                if (locked)
                    callStdcall("ip", comVtable(mediaBuf, 4), mediaBuf);
                releaseCom(mediaBuf);
            }
        }

        @Override
        public void seek(double seconds) throws IOException {
            synchronized (lock) {
                if (closed)
                    return;
                while (!videoQueue.isEmpty()) {
                    videoQueue.pollFirst().releaseFrame();
                }
                audioQueue.clear();
                videoStreamEos = false;
                audioStreamEos = false;
                try (Arena callArena = Arena.ofConfined()) {
                    MemorySegment pv = callArena.allocate(24, 8);
                    pv.set(JAVA_SHORT, 0, VT_I8);
                    pv.set(JAVA_LONG, 8, (long) Math.max(0.0, seconds * 10_000_000.0));
                    // IMFSourceReader::SetCurrentPosition (vtable index 8)
                    int hr = (int) callStdcall("ippp", comVtable(reader, 8), reader, GUID_NULL, pv);
                    if (hr < 0) {
                        throw new IOException("SetCurrentPosition failed: 0x" + Integer.toHexString(hr));
                    }
                }
            }
        }

        @Override
        public void close() {
            synchronized (lock) {
                if (closed)
                    return;
                closed = true;
                while (!videoQueue.isEmpty()) {
                    videoQueue.pollFirst().releaseFrame();
                }
                audioQueue.clear();
                if (videoPool != null) {
                    videoPool.close();
                    videoPool = null;
                }
                releaseCom(reader);
                releaseCom(byteStream);
                releaseCom(iStream);
                if (MF_REFS.decrementAndGet() == 0) {
                    callStdcall("i", sym.mfShutdown);
                }
                arena.close();
                if (needCoUninit) {
                    callStdcall("v", sym.coUninit);
                }
            }
        }
    }
}
