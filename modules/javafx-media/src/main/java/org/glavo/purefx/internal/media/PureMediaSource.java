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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;

/// Unified media input abstraction covering file, jar, jrt, resource, HTTP(S), and virtual URIs.
public final class PureMediaSource {
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private final URI uri;
    private final String scheme;
    private final String contentType;
    private final long contentLength;

    public PureMediaSource(URI uri, String contentType, long contentLength) {
        this.uri = uri;
        this.scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        this.contentType = contentType == null ? "application/octet-stream" : contentType;
        this.contentLength = contentLength;
    }

    public URI uri() {
        return uri;
    }

    public String scheme() {
        return scheme;
    }

    public String contentType() {
        return contentType;
    }

    public long contentLength() {
        return contentLength;
    }

    public boolean isLocalFile() {
        return "file".equals(scheme);
    }

    public boolean isHttp() {
        return "http".equals(scheme) || "https".equals(scheme);
    }

    public boolean isEmbedded() {
        return "jar".equals(scheme) || "jrt".equals(scheme) || "resource".equals(scheme);
    }

    public Path toPath() {
        return Path.of(uri);
    }

    /// Opens a fresh sequential input stream starting at byte 0.
    public InputStream openStream() throws IOException {
        if (isLocalFile()) {
            return Files.newInputStream(toPath());
        }
        if (isHttp()) {
            try {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(30))
                        .GET()
                        .build();
                HttpResponse<InputStream> response = HTTP_CLIENT.send(request,
                        HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() >= 400) {
                    response.body().close();
                    throw new IOException("HTTP " + response.statusCode() + " for " + uri);
                }
                return response.body();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted opening " + uri, e);
            }
        }
        return uri.toURL().openStream();
    }

    /// Reads the entire resource into memory for small clips or embedded byte-stream backends.
    public byte[] readAllBytes() throws IOException {
        try (InputStream in = openStream()) {
            return in.readAllBytes();
        }
    }

    /// Wraps an in-memory byte array as an input stream.
    public static InputStream memoryStream(byte[] data) {
        return new ByteArrayInputStream(data);
    }
}
