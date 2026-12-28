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

import com.sun.media.jfxmedia.MediaError;
import com.sun.media.jfxmedia.MediaException;
import com.sun.media.jfxmedia.locator.Locator;
import com.sun.media.jfxmedia.logging.Logger;
import java.net.URI;
import java.util.Locale;

/// Content-type detection and error forwarding helpers without native dependencies.
public final class PureMediaUtils {
    public static final int MAX_FILE_SIGNATURE_LENGTH = 22;

    public static final String CONTENT_TYPE_AIFF = "audio/x-aiff";
    public static final String CONTENT_TYPE_MP3 = "audio/mp3";
    public static final String CONTENT_TYPE_MPA = "audio/mpeg";
    public static final String CONTENT_TYPE_WAV = "audio/x-wav";
    public static final String CONTENT_TYPE_JFX = "video/x-javafx";
    public static final String CONTENT_TYPE_FLV = "video/x-flv";
    public static final String CONTENT_TYPE_MP4 = "video/mp4";
    public static final String CONTENT_TYPE_M4A = "audio/x-m4a";
    public static final String CONTENT_TYPE_M4V = "video/x-m4v";
    public static final String CONTENT_TYPE_M3U8 = "application/vnd.apple.mpegurl";
    public static final String CONTENT_TYPE_M3U = "audio/mpegurl";

    private PureMediaUtils() {}

    public static String fileSignatureToContentType(byte[] buf, int size) throws MediaException {
        if (size < 12 || buf.length < 12) {
            throw new MediaException("Empty signature!");
        }
        int b0 = buf[0] & 0xff;
        int b1 = buf[1] & 0xff;
        int b2 = buf[2] & 0xff;
        int b3 = buf[3] & 0xff;
        int tag0 = (b0 << 24) | (b1 << 16) | (b2 << 8) | b3;
        int tag8 = ((buf[8] & 0xff) << 24) | ((buf[9] & 0xff) << 16) | ((buf[10] & 0xff) << 8) | (buf[11] & 0xff);

        if (b0 == 'F' && b1 == 'L' && b2 == 'V') {
            return CONTENT_TYPE_JFX;
        }
        if (tag0 == 0x52494646 && tag8 == 0x57415645) { // RIFF....WAVE
            if (size >= MAX_FILE_SIGNATURE_LENGTH && buf.length >= MAX_FILE_SIGNATURE_LENGTH) {
                int tag12 = ((buf[12] & 0xff) << 24) | ((buf[13] & 0xff) << 16) | ((buf[14] & 0xff) << 8)
                        | (buf[15] & 0xff);
                if (tag12 == 0x666d7420) { // fmt
                    int format = (buf[20] & 0xff) | ((buf[21] & 0xff) << 8);
                    if (format == 0x0001 || format == 0x0003 || format == 0xFFFE) {
                        return CONTENT_TYPE_WAV;
                    }
                    throw new MediaException("Compressed WAVE is not supported!");
                }
            }
            return CONTENT_TYPE_WAV;
        }
        if (tag0 == 0x464f524d && (tag8 == 0x41494646 || tag8 == 0x41494643)) { // FORM....AIFF/AIFC
            return CONTENT_TYPE_AIFF;
        }
        if (b0 == 'I' && b1 == 'D' && b2 == '3') {
            return CONTENT_TYPE_MPA;
        }
        if (b0 == 0xff && (b1 & 0xe0) == 0xe0 && (b1 & 0x18) != 0x08 && (b1 & 0x06) != 0x00) {
            return CONTENT_TYPE_MPA;
        }
        int tag4 = ((buf[4] & 0xff) << 24) | ((buf[5] & 0xff) << 16) | ((buf[6] & 0xff) << 8) | (buf[7] & 0xff);
        if (tag4 == 0x66747970) { // ftyp
            if (tag8 == 0x4d344120)
                return CONTENT_TYPE_M4A; // 'M4A '
            if (tag8 == 0x4d345620)
                return CONTENT_TYPE_M4V; // 'M4V '
            if (tag8 == 0x6d703432 || tag8 == 0x69736f6d || tag8 == 0x4d503420
                    || tag8 == 0x6d703431 || tag8 == 0x61766331 || tag8 == 0x69736f32
                    || tag8 == 0x71742020) {
                return CONTENT_TYPE_MP4;
            }
        }
        if (b0 == '#' && b1 == 'E' && b2 == 'X' && b3 == 'T' && buf[4] == 'M' && buf[5] == '3' && buf[6] == 'U') {
            return CONTENT_TYPE_M3U8;
        }
        throw new MediaException("Unrecognized file signature!");
    }

    public static String filenameToContentType(URI uri) {
        String fileName = getFilenameFromURI(uri);
        if (fileName == null) {
            return Locator.DEFAULT_CONTENT_TYPE;
        }
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex != -1) {
            String extension = fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT);
            return switch (extension) {
                case "aif", "aiff", "aifc" -> CONTENT_TYPE_AIFF;
                case "flv", "fxm" -> CONTENT_TYPE_JFX;
                case "mp3" -> CONTENT_TYPE_MPA;
                case "wav" -> CONTENT_TYPE_WAV;
                case "mp4" -> CONTENT_TYPE_MP4;
                case "m4a" -> CONTENT_TYPE_M4A;
                case "m4v" -> CONTENT_TYPE_M4V;
                case "m3u8" -> CONTENT_TYPE_M3U8;
                case "m3u" -> CONTENT_TYPE_M3U;
                default -> Locator.DEFAULT_CONTENT_TYPE;
            };
        }
        return Locator.DEFAULT_CONTENT_TYPE;
    }

    public static String getFilenameFromURI(URI uri) {
        String scheme = uri.getScheme();
        if (scheme == null) {
            return null;
        }
        if ("jar".equalsIgnoreCase(scheme)) {
            String raw = uri.toASCIIString();
            int sep = raw.lastIndexOf("!/");
            if (sep < 0 || sep + 2 >= raw.length()) {
                return null;
            }
            String entry = raw.substring(sep + 2);
            int slash = entry.lastIndexOf('/');
            return slash >= 0 ? entry.substring(slash + 1) : entry;
        }
        String path = uri.getPath();
        if (path == null) {
            return null;
        }
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    public static void warning(Object source, String message) {
        if (source != null && message != null) {
            Logger.logMsg(Logger.WARNING, source.getClass().getName() + ": " + message);
        }
    }

    public static void error(Object source, int errCode, String message, Throwable cause) {
        if (Logger.canLog(Logger.ERROR)) {
            Logger.logMsg(Logger.ERROR, message == null ? "Media error " + errCode : message);
        }
        boolean dispatched = PureMediaRuntime.getDefault().notifyError(source, errCode, message);
        if (!dispatched) {
            throw cause instanceof MediaException me ? me : new MediaException(message, cause);
        }
    }

    public static void error(Object source, MediaError error) {
        error(source, error.code(), error.description(), new MediaException(error.description(), null, error));
    }
}
