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

package org.glavo.purefx.internal.glass.spi.host;

import org.jetbrains.annotations.*;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/// Optional external actions. Implementations validate before invoking the shell.
@NotNullByDefault
@SuppressWarnings("exports")
public interface DesktopLaunchCapability {
    /// Requests the default handler for HTTP, HTTPS or mail.
    CompletableFuture<Boolean> openURI(URI uri);

    /// Opens an existing local file or directory.
    CompletableFuture<Boolean> openPath(Path path);

    /// Selects an existing item in the file manager.
    CompletableFuture<Boolean> revealInFileManager(Path path);

    /// Rejects unsafe schemes, missing hosts and literal or percent-encoded controls.
    static URI validateExternalURI(URI uri) {
        if (uri == null || !uri.isAbsolute())
            throw new IllegalArgumentException("Absolute URI required");
        String scheme = uri.getScheme();
        if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
            if (uri.getHost() == null || uri.getHost().isBlank())
                throw new IllegalArgumentException("Missing host");
        } else if (!"mailto".equalsIgnoreCase(scheme)) {
            throw new IllegalArgumentException("Unsupported URI scheme");
        }
        String text = uri.toASCIIString();
        for (int i = 0; i < text.length(); i++) {
            int c = text.charAt(i);
            if (c == '%') {
                c = Integer.parseInt(text, i + 1, i + 3, 16);
                i += 2;
            }
            if (c < 32 || c == 127)
                throw new IllegalArgumentException("Control character in URI");
        }
        return uri;
    }

    /// Returns the normalized absolute path without resolving links.
    static Path validateLocalPath(Path path) {
        if (path == null || path.toString().indexOf(0) >= 0)
            throw new IllegalArgumentException("Invalid path");
        return path.toAbsolutePath().normalize();
    }
}
