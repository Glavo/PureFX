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
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.util.List;
import java.util.Optional;
import org.glavo.purefx.internal.media.PureMediaBackend;
import org.glavo.purefx.internal.media.PureMediaDecoder;
import org.glavo.purefx.internal.media.PureMediaSource;

import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.media.system.MediaSystemABI.*;

/// Detected FFmpeg library versions. The probe provides no playback capabilities.
@SuppressWarnings("restricted")
public record FFmpegBackend(int formatMajorVersion, int codecMajorVersion) implements PureMediaBackend {
    public static Optional<PureMediaBackend> create() {
        Optional<SymbolLookup> fmt;
        Optional<SymbolLookup> cod;
        Optional<SymbolLookup> util;
        Optional<SymbolLookup> sws;
        Optional<SymbolLookup> swr;
        if (isWindows()) {
            fmt = tryLoadLibrary("avformat-61.dll", "avformat-60.dll", "avformat-59.dll");
            cod = tryLoadLibrary("avcodec-61.dll", "avcodec-60.dll", "avcodec-59.dll");
            util = tryLoadLibrary("avutil-59.dll", "avutil-58.dll", "avutil-57.dll");
            sws = tryLoadLibrary("swscale-8.dll", "swscale-7.dll", "swscale-6.dll");
            swr = tryLoadLibrary("swresample-5.dll", "swresample-4.dll");
        } else if (isMacOS()) {
            fmt = tryLoadLibrary("libavformat.61.dylib", "libavformat.60.dylib", "libavformat.59.dylib");
            cod = tryLoadLibrary("libavcodec.61.dylib", "libavcodec.60.dylib", "libavcodec.59.dylib");
            util = tryLoadLibrary("libavutil.59.dylib", "libavutil.58.dylib", "libavutil.57.dylib");
            sws = tryLoadLibrary("libswscale.8.dylib", "libswscale.7.dylib", "libswscale.6.dylib");
            swr = tryLoadLibrary("libswresample.5.dylib", "libswresample.4.dylib");
        } else {
            fmt = tryLoadLibrary("libavformat.so.61", "libavformat.so.60", "libavformat.so.59");
            cod = tryLoadLibrary("libavcodec.so.61", "libavcodec.so.60", "libavcodec.so.59");
            util = tryLoadLibrary("libavutil.so.59", "libavutil.so.58", "libavutil.so.57");
            sws = tryLoadLibrary("libswscale.so.8", "libswscale.so.7", "libswscale.so.6");
            swr = tryLoadLibrary("libswresample.so.5", "libswresample.so.4");
        }
        if (fmt.isEmpty() || cod.isEmpty() || util.isEmpty() || sws.isEmpty() || swr.isEmpty()) {
            return Optional.empty();
        }
        MemorySegment fmtVer = fmt.get().find("avformat_version").orElse(NULL);
        MemorySegment codVer = cod.get().find("avcodec_version").orElse(NULL);
        if (fmtVer.address() == 0 || codVer.address() == 0) {
            return Optional.empty();
        }
        int fMajor = ((int) call("i", fmtVer)) >>> 16;
        int cMajor = ((int) call("i", codVer)) >>> 16;
        if (fMajor < 59 || fMajor > 61 || cMajor < 59 || cMajor > 61) {
            return Optional.empty();
        }
        return Optional.of(new FFmpegBackend(fMajor, cMajor));
    }

    @Override
    public String id() {
        return "ffmpeg";
    }

    @Override
    public List<String> supportedContentTypes() {
        return List.of();
    }

    @Override
    public boolean supportsContentType(String contentType) {
        return false;
    }

    @Override
    public boolean supportsProtocol(String protocol) {
        return false;
    }

    @Override
    public PureMediaDecoder openDecoder(PureMediaSource source) throws MediaException {
        throw new MediaException(
                "FFmpeg detected (libavformat " + formatMajorVersion + ", libavcodec " + codecMajorVersion
                        + "). Playback requires Media Foundation, AVFoundation or GStreamer 1.0.",
                null, MediaError.ERROR_LOCATOR_UNSUPPORTED_MEDIA_FORMAT);
    }
}
