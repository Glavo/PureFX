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

package org.glavo.purefx.internal.glass.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/// Selects the first filesystem Unix socket in a bus address list.
@NotNullByDefault
public final class DBusAddress {
    /// Static parser.
    private DBusAddress() {}

    /// Skips abstract sockets and unsupported transports.
    public static @Nullable Path parse(String raw) {
        for (String address : raw.split(";")) {
            if (!address.startsWith("unix:"))
                continue;
            for (String part : address.substring(5).split(",")) {
                if (!part.startsWith("path="))
                    continue;
                try {
                    var path = Path
                            .of(URLDecoder.decode(part.substring(5).replace("+", "%2B"), StandardCharsets.UTF_8));
                    if (!path.toString().isBlank())
                        return path;
                } catch (IllegalArgumentException ignored) {
                    // Continue to alternative addresses.
                }
            }
        }
        return null;
    }
}
