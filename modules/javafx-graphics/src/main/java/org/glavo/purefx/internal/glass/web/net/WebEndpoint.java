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

package org.glavo.purefx.internal.glass.web.net;

import org.glavo.purefx.internal.glass.web.WebConfig;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketAddress;
import java.net.UnixDomainSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Properties;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Discovery information for a single server lifetime.
@NotNullByDefault
final class WebEndpoint implements AutoCloseable {
    private static final String PREFIX = "purefx.web.bound.";
    private final Properties fields = new Properties();
    private final String token;
    private final @Nullable Path file;

    WebEndpoint(WebConfig config, SocketAddress address) throws IOException {
        file = config.endpointFile();
        if (config.requireToken()) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } else {
            token = "";
        }
        fields.setProperty("token", token);
        if (address instanceof InetSocketAddress tcp) {
            String host = tcp.getAddress().getHostAddress();
            int port = tcp.getPort();
            fields.setProperty("host", host);
            fields.setProperty("port", Integer.toString(port));
            fields.setProperty("socket", "");
            var urls = new LinkedHashSet<String>();
            if (tcp.getAddress().isAnyLocalAddress()) {
                urls.add(url("127.0.0.1", port));
                try (var interfaces = NetworkInterface.networkInterfaces()) {
                    interfaces.flatMap(NetworkInterface::inetAddresses)
                            .filter(ip -> ip instanceof Inet4Address && !ip.isLoopbackAddress())
                            .forEach(ip -> urls.add(url(ip.getHostAddress(), port)));
                }
            } else {
                urls.add(url(host, port));
            }
            fields.setProperty("url", urls.getFirst());
            fields.setProperty("urls", String.join(",", urls));
        } else {
            var path = ((UnixDomainSocketAddress) address).getPath();
            fields.setProperty("host", "");
            fields.setProperty("port", "");
            fields.setProperty("socket", path.toString());
            fields.setProperty("url", "");
            fields.setProperty("urls", "");
        }
    }

    private String url(String host, int port) {
        String authority = host.contains(":") ? "[" + host + "]" : host;
        return "http://" + authority + ":" + port + "/" + (token.isEmpty() ? "" : "?token=" + token);
    }

    boolean authenticated(String query) {
        if (token.isEmpty()) return true;
        boolean matched = false;
        for (String part : query.split("&")) {
            if (part.startsWith("token=")) {
                if (matched || !MessageDigest.isEqual(token.getBytes(UTF_8), part.substring(6).getBytes(UTF_8))) {
                    return false;
                }
                matched = true;
            }
        }
        return matched;
    }

    void publish(WebConfig config) throws IOException {
        if (file != null) {
            var temporary = Files.createTempFile(file.toAbsolutePath().getParent(), ".purefx-", ".tmp");
            try {
                try (var stream = Files.newOutputStream(temporary)) {
                    fields.store(stream, "PureFX Web endpoint");
                }
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        fields.forEach((key, value) -> System.setProperty(PREFIX + key, (String) value));
        if (!config.quiet()) {
            var banner = new StringBuilder("PureFX Web host listening:\n");
            if (config.socket() != null) {
                banner.append("  Socket:  ").append(config.socket()).append('\n');
                if (!token.isEmpty()) banner.append("  Token:   ").append(token).append('\n');
            } else {
                for (String url : fields.getProperty("urls").split(",")) {
                    boolean local = url.startsWith("http://127.") || url.startsWith("http://[0:0:0:0:0:0:0:1]");
                    banner.append(local ? "  Local:   " : "  Network: ").append(url).append('\n');
                }
            }
            System.err.print(banner);
        }
        if (config.openBrowser() && config.socket() == null) {
            openBrowser(fields.getProperty("url"));
        }
    }

    private static void openBrowser(String url) {
        String os = System.getProperty("os.name", "");
        var process = os.startsWith("Windows")
                ? new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url)
                : new ProcessBuilder(os.startsWith("Mac") ? "open" : "xdg-open", url);
        try {
            process.redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            WebServer.LOG.log(System.Logger.Level.WARNING, "Cannot start the default browser", e);
        }
    }

    @Override
    public void close() {
        fields.forEach((key, value) -> System.getProperties().remove(PREFIX + key, value));
        if (file != null && Files.isRegularFile(file)) {
            try {
                var current = new Properties();
                try (var stream = Files.newInputStream(file)) {
                    current.load(stream);
                }
                if (current.equals(fields)) Files.deleteIfExists(file);
            } catch (IOException | IllegalArgumentException e) {
                WebServer.LOG.log(System.Logger.Level.WARNING, "Cannot remove the web endpoint file", e);
            }
        }
    }
}
