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

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/// Minimal pure-Java ID3v2.3 / ID3v2.4 metadata tag reader for MP3 streams.
public final class Id3MetadataParser {
    private Id3MetadataParser() {}

    public static Map<String, Object> parse(byte[] data) {
        Map<String, Object> result = new HashMap<>();
        if (data.length < 10 || data[0] != 'I' || data[1] != 'D' || data[2] != '3') {
            return result;
        }
        int major = data[3] & 0xff;
        int tagSize = synchsafe(data, 6);
        int end = Math.min(data.length, 10 + tagSize);
        int pos = 10;
        while (pos + 10 <= end) {
            String frameId = new String(data, pos, 4, StandardCharsets.US_ASCII);
            if (frameId.charAt(0) == 0) {
                break;
            }
            int size = major >= 4 ? synchsafe(data, pos + 4) : i32be(data, pos + 4);
            pos += 10;
            if (size <= 0 || pos + size > end) {
                break;
            }
            switch (frameId) {
                case "TIT2" -> putText(result, "title", data, pos, size);
                case "TPE1" -> putText(result, "artist", data, pos, size);
                case "TPE2" -> putText(result, "album artist", data, pos, size);
                case "TALB" -> putText(result, "album", data, pos, size);
                case "TCON" -> putText(result, "genre", data, pos, size);
                case "TCOM" -> putText(result, "composer", data, pos, size);
                case "TYER", "TDRC" -> putText(result, "year", data, pos, size);
                case "TRCK" -> putText(result, "track number", data, pos, size);
                default -> {
                }
            }
            pos += size;
        }
        return result;
    }

    private static void putText(Map<String, Object> out, String key, byte[] data, int off, int len) {
        if (len <= 1) {
            return;
        }
        int encoding = data[off] & 0xff;
        String text = switch (encoding) {
            case 0 -> new String(data, off + 1, len - 1, StandardCharsets.ISO_8859_1);
            case 1 -> new String(data, off + 1, len - 1, StandardCharsets.UTF_16);
            case 2 -> new String(data, off + 1, len - 1, StandardCharsets.UTF_16BE);
            default -> new String(data, off + 1, len - 1, StandardCharsets.UTF_8);
        };
        int nul = text.indexOf('\0');
        if (nul >= 0) {
            text = text.substring(0, nul);
        }
        text = text.trim();
        if (!text.isEmpty()) {
            out.put(key, text);
        }
    }

    private static int synchsafe(byte[] b, int p) {
        return ((b[p] & 0x7f) << 21) | ((b[p + 1] & 0x7f) << 14) | ((b[p + 2] & 0x7f) << 7) | (b[p + 3] & 0x7f);
    }

    private static int i32be(byte[] b, int p) {
        return ((b[p] & 0xff) << 24) | ((b[p + 1] & 0xff) << 16) | ((b[p + 2] & 0xff) << 8) | (b[p + 3] & 0xff);
    }
}
