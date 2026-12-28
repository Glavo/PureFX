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

package org.glavo.purefx.internal.glass.xdg.internal;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Local file paths carried by text/uri-list offers.
@NotNullByDefault
public final class XDGURIList {
    /// Static conversions only.
    private XDGURIList() {}

    /// Emits ASCII URIs separated by CRLF.
    public static String format(List<Path> files) {
        var result = new StringBuilder();
        for (var path : files)
            result.append(path.toUri().toASCIIString()).append("\r\n");
        return result.toString();
    }

    /// Ignores comments, nonlocal URIs and malformed entries independently.
    public static @Unmodifiable List<Path> parse(String text) {
        var result = new ArrayList<Path>();
        text.lines().map(String::strip).forEach(line -> {
            if (line.isEmpty() || line.startsWith("#"))
                return;
            try {
                var uri = URI.create(line);
                if ("file".equalsIgnoreCase(uri.getScheme()) && uri.getAuthority() == null) {
                    result.add(Path.of(uri));
                }
            } catch (IllegalArgumentException ignored) {
                // Continue with the next offered file.
            }
        });
        return List.copyOf(result);
    }
}
