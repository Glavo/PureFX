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
import java.net.URI;
import java.util.List;
import java.util.Map;

/// A single available media decoding backend.
public interface PureMediaBackend {
    /// Backend identifier (e.g., {@code mf}, {@code avfoundation}, {@code gstreamer}, {@code wav}, {@code synthetic}).
    String id();

    /// Content types advertised by this backend.
    List<String> supportedContentTypes();

    /// Returns {@code true} if this backend supports the given content type.
    boolean supportsContentType(String contentType);

    /// Returns {@code true} if this backend supports the given protocol.
    boolean supportsProtocol(String protocol);

    /// Returns {@code true} for virtual URI schemes synthesized without network or disk access.
    default boolean isVirtualProtocol(String protocol) {
        return false;
    }

    /// Determines content type for a virtual URI scheme.
    default String probeVirtualContentType(URI uri) {
        return "application/octet-stream";
    }

    /// Opens a decoding session for the supplied media source.
    PureMediaDecoder openDecoder(PureMediaSource source) throws MediaException;

    /// Optionally parses container metadata without decoding full playback streams.
    default Map<String, Object> parseMetadata(PureMediaSource source) {
        return Map.of();
    }
}
