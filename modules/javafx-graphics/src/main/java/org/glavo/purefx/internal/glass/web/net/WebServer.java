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

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.net.URI;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.Channel;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.US_ASCII;

/// One bounded HTTP request per connection, optionally upgraded to a WebSocket.
@NotNullByDefault
public final class WebServer implements AutoCloseable {
    static final System.Logger LOG = System.getLogger("org.glavo.purefx.web");
    private static final int MAX_CONNECTIONS = 128;
    private static final int MAX_HEADER_BYTES = 16 * 1024;
    private static final Pattern HEADER = Pattern.compile("[a-zA-Z0-9!#$%&'*+.^_|~\\x60-]+");
    private static final Pattern SCRIPT = Pattern.compile("/[a-zA-Z0-9_-]+\\.js");
    private static final String RESOURCES = "/org/glavo/purefx/internal/glass/web/client";

    /// Callbacks are serialized for each peer and run off the event thread.
    @NotNullByDefault
    public interface Listener {
        void onOpen(WebSocketPeer peer);
        void onText(WebSocketPeer peer, String text);
        void onBinary(WebSocketPeer peer, byte[] data);
        void onClose(WebSocketPeer peer);
    }

    private final WebConfig config;
    private final Listener listener;
    private final Set<SocketChannel> connections = new HashSet<>();
    private final ScheduledThreadPoolExecutor deadlines = new ScheduledThreadPoolExecutor(
            1, Thread.ofVirtual().name("PureFX Web deadline").factory());
    private @Nullable ServerSocketChannel server;
    private @Nullable WebEndpoint endpoint;
    private @Nullable BasicFileAttributes socketFile;
    private volatile boolean closed;

    public WebServer(WebConfig config, Listener listener) {
        this.config = config;
        this.listener = listener;
        deadlines.setRemoveOnCancelPolicy(true);
    }

    /// Binds the listener and publishes the endpoint before returning.
    public synchronized void start() throws IOException {
        if (server != null || closed) throw new IllegalStateException("Web server already started or closed");
        try {
            if (config.socket() == null) {
                server = ServerSocketChannel.open();
                server.bind(new InetSocketAddress(InetAddress.getByName(config.host()), config.port()));
            } else {
                server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
                server.bind(UnixDomainSocketAddress.of(config.socket()));
                socketFile = socketAttributes();
            }
            var bound = new WebEndpoint(config, server.getLocalAddress());
            bound.publish(config);
            endpoint = bound;
            var channel = server;
            Thread.ofVirtual().name("PureFX Web listener").start(() -> accept(channel, bound));
        } catch (IOException | RuntimeException failure) {
            close();
            throw failure;
        }
    }

    private BasicFileAttributes socketAttributes() throws IOException {
        return Files.readAttributes(config.socket(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        if (server != null) disconnect(server);
        connections.forEach(WebServer::disconnect);
        deadlines.shutdownNow();
        if (endpoint != null) endpoint.close();
        if (socketFile != null && Files.exists(config.socket(), LinkOption.NOFOLLOW_LINKS)) {
            try {
                var current = socketAttributes();
                // Windows may not supply a file key for an AF_UNIX reparse point.
                boolean owned = socketFile.fileKey() != null
                        ? socketFile.fileKey().equals(current.fileKey())
                        : current.creationTime().equals(socketFile.creationTime())
                        && current.isOther() == socketFile.isOther() && !current.isSymbolicLink()
                        && !current.isDirectory() && current.size() == socketFile.size();
                if (owned) Files.deleteIfExists(config.socket());
            } catch (IOException e) {
                LOG.log(System.Logger.Level.WARNING, "Cannot remove the web Unix socket", e);
            }
        }
    }

    private static void disconnect(Channel channel) {
        try {
            channel.close();
        } catch (IOException ignored) {
            // Already disconnected.
        }
    }

    private void accept(ServerSocketChannel channel, WebEndpoint bound) {
        try {
            while (!closed) {
                var socket = channel.accept();
                synchronized (this) {
                    if (closed || connections.size() >= MAX_CONNECTIONS) {
                        disconnect(socket);
                        continue;
                    }
                    connections.add(socket);
                    var deadline = deadlines.schedule(() -> disconnect(socket), 15, TimeUnit.SECONDS);
                    Thread.ofVirtual().name("PureFX Web reader").start(() -> {
                        try (socket) {
                            if (config.socket() == null) socket.setOption(StandardSocketOptions.TCP_NODELAY, true);
                            var input = new DataInputStream(new BufferedInputStream(Channels.newInputStream(socket)));
                            String[] lines = readHeader(input);
                            deadline.cancel(false);
                            if (lines == null) error(socket, "431 Request Header Fields Too Large");
                            else route(socket, input, lines, bound);
                        } catch (IOException ignored) {
                            // EOF and resets end only this connection.
                        } catch (RuntimeException failure) {
                            LOG.log(System.Logger.Level.WARNING, "Web connection failed", failure);
                        } finally {
                            deadline.cancel(false);
                            synchronized (this) {
                                connections.remove(socket);
                            }
                        }
                    });
                }
            }
        } catch (IOException failure) {
            if (!closed) {
                LOG.log(System.Logger.Level.ERROR, "Web listener failed", failure);
                close();
            }
        }
    }

    private static String @Nullable [] readHeader(DataInputStream input) throws IOException {
        var header = new ByteArrayOutputStream();
        int suffix = 0;
        do {
            if (header.size() >= MAX_HEADER_BYTES) return null;
            int b = input.readUnsignedByte();
            header.write(b);
            suffix = (suffix << 8) | b;
        } while (suffix != 0x0d0a0d0a);
        return header.toString(ISO_8859_1).split("\r\n");
    }

    private void route(SocketChannel socket, DataInputStream input, String[] lines, WebEndpoint bound)
            throws IOException {
        String[] request = lines.length == 0 ? new String[0] : lines[0].split(" ", -1);
        if (request.length != 3 || !request[2].equals("HTTP/1.1") || !request[1].startsWith("/")) {
            error(socket, "400 Bad Request");
            return;
        }
        if (!request[0].equals("GET")) {
            error(socket, "405 Method Not Allowed");
            return;
        }
        var headers = new HashMap<String, String>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int p = line.indexOf(':');
            if (p <= 0 || line.indexOf('\r') >= 0 || line.indexOf('\n') >= 0
                    || !HEADER.matcher(line.substring(0, p)).matches()
                    || headers.put(line.substring(0, p).toLowerCase(Locale.ROOT), line.substring(p + 1).trim()) != null) {
                error(socket, "400 Bad Request");
                return;
            }
        }
        String host = headers.getOrDefault("host", "");
        if (host.isBlank() || headers.containsKey("transfer-encoding")
                || !headers.getOrDefault("content-length", "0").equals("0")) {
            error(socket, "400 Bad Request");
            return;
        }
        int mark = request[1].indexOf('?');
        String route = mark < 0 ? request[1] : request[1].substring(0, mark);
        String query = mark < 0 ? "" : request[1].substring(mark + 1);
        if (route.equals("/")) route = "/index.html";
        if (route.equals("/ws") && !bound.authenticated(query)) {
            error(socket, "401 Unauthorized");
            return;
        }
        if (route.equals("/ws")) {
            upgrade(socket, input, headers, host);
        } else {
            resource(socket, route);
        }
    }

    private static void resource(SocketChannel socket, String route) throws IOException {
        String type;
        if (route.equals("/index.html")) type = "text/html";
        else if (route.equals("/style.css")) type = "text/css";
        else if (SCRIPT.matcher(route).matches()) type = "text/javascript";
        else {
            error(socket, "404 Not Found");
            return;
        }
        try (var stream = WebServer.class.getResourceAsStream(RESOURCES + route)) {
            if (stream == null) {
                error(socket, "404 Not Found");
                return;
            }
            byte[] body = stream.readAllBytes();
            send(socket, "HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\nContent-Type: " + type
                    + "; charset=utf-8\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n"
                    + "Referrer-Policy: no-referrer\r\nContent-Security-Policy: frame-ancestors 'none'; "
                    + "object-src 'none'; base-uri 'none'\r\nConnection: close\r\n\r\n");
            var buffer = ByteBuffer.wrap(body);
            while (buffer.hasRemaining()) socket.write(buffer);
        }
    }

    private void upgrade(SocketChannel socket, DataInputStream input, Map<String, String> headers, String host)
            throws IOException {
        String key = headers.getOrDefault("sec-websocket-key", "");
        if (!"websocket".equalsIgnoreCase(headers.get("upgrade"))
                || !containsUpgrade(headers.getOrDefault("connection", ""))
                || !"13".equals(headers.get("sec-websocket-version")) || !validKey(key)) {
            error(socket, "400 Bad Request");
            return;
        }
        if (!allowed(socket, host, headers.getOrDefault("origin", ""))) {
            error(socket, "403 Forbidden");
            return;
        }
        send(socket, "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + acceptKey(key) + "\r\n\r\n");
        LOG.log(System.Logger.Level.DEBUG, "Web client connected");
        try (var peer = new WebSocketPeer(socket)) {
            // A blocked Windows socket writer must not starve the virtual reader.
            Thread.Builder writer = System.getProperty("os.name", "").startsWith("Windows")
                    ? Thread.ofPlatform().daemon() : Thread.ofVirtual();
            writer.name("PureFX Web writer").start(peer::writeLoop);
            try {
                listener.onOpen(peer);
                peer.readLoop(input, listener);
            } finally {
                listener.onClose(peer);
                LOG.log(System.Logger.Level.DEBUG, "Web client disconnected");
            }
        }
    }

    private boolean allowed(SocketChannel socket, String host, String origin) throws IOException {
        if (!origin.equalsIgnoreCase("http://" + host) && !origin.equalsIgnoreCase("https://" + host)) {
            return false;
        }
        try {
            URI uri = URI.create(origin);
            String name = uri.getHost();
            if (name == null || uri.getUserInfo() != null || !uri.getRawPath().isEmpty()
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) return false;
            if (config.socket() != null || config.requireToken()) return true;
            var address = (InetSocketAddress) socket.getLocalAddress();
            int port = uri.getPort() == -1 ? 80 : uri.getPort();
            if (port != address.getPort() || !uri.getScheme().equalsIgnoreCase("http")) return false;
            if (name.equalsIgnoreCase("localhost")) return address.getAddress().isLoopbackAddress();
            if (name.equalsIgnoreCase(config.host()) && !address.getAddress().isAnyLocalAddress()) return true;
            return InetAddress.ofLiteral(name).equals(address.getAddress());
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static boolean containsUpgrade(String value) {
        for (String token : value.split(",")) if (token.trim().equalsIgnoreCase("upgrade")) return true;
        return false;
    }

    private static boolean validKey(String key) {
        try {
            return Base64.getDecoder().decode(key).length == 16;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static String acceptKey(String key) {
        try {
            var bytes = (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(US_ASCII);
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new AssertionError(missing);
        }
    }

    private static void error(SocketChannel socket, String status) throws IOException {
        send(socket, "HTTP/1.1 " + status + "\r\nContent-Length: 0\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n");
    }

    private static void send(SocketChannel socket, String message) throws IOException {
        var buffer = ByteBuffer.wrap(message.getBytes(US_ASCII));
        while (buffer.hasRemaining()) socket.write(buffer);
    }
}
