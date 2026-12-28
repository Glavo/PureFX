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

package org.glavo.purefx.internal.glass.web;

import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Startup settings for the explicit web platform.
@NotNullByDefault
public record WebConfig(String host, int port, @Nullable Path socket, boolean requireToken, boolean quiet,
                        @Nullable Path endpointFile, boolean openBrowser) {

    public WebConfig {
        if (host.isBlank() || port < 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid PureFX web listen address");
        }
        if (socket != null && endpointFile != null
                && socket.toAbsolutePath().normalize().equals(endpointFile.toAbsolutePath().normalize())) {
            throw new IllegalArgumentException("Web socket and endpoint file must have distinct paths");
        }
    }

    public static WebConfig load() {
        return load(System.getProperties(), System.getenv());
    }

    public static WebConfig load(Properties properties, Map<String, String> environment) {
        @NotNullByDefault
        record Options(Properties properties, Map<String, String> environment) {
            String get(String name, String variable, String fallback) {
                return properties.getProperty("purefx.web." + name,
                        environment.getOrDefault("PUREFX_WEB_" + variable, fallback)).strip();
            }

            boolean flag(String name, String variable) {
                String value = get(name, variable, "false");
                if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                    throw new IllegalArgumentException("Invalid boolean for purefx.web." + name);
                }
                return Boolean.parseBoolean(value);
            }

            @Nullable Path path(String name, String variable) {
                String value = get(name, variable, "");
                return value.isEmpty() ? null : Path.of(value).toAbsolutePath().normalize();
            }
        }
        var options = new Options(properties, environment);
        boolean requireToken = switch (options.get("auth", "AUTH", "token")) {
            case "token" -> true;
            case "none" -> false;
            default -> throw new IllegalArgumentException("purefx.web.auth must be token or none");
        };
        return new WebConfig(options.get("host", "HOST", "127.0.0.1"),
                Integer.parseInt(options.get("port", "PORT", "0")),
                options.path("socket", "SOCKET"), requireToken,
                options.flag("quiet", "QUIET"), options.path("endpointFile", "ENDPOINT_FILE"),
                options.flag("openBrowser", "OPEN_BROWSER"));
    }
}
