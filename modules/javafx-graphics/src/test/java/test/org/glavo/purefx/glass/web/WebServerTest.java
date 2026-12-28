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

package test.org.glavo.purefx.glass.web;

import org.glavo.purefx.internal.glass.web.WebConfig;
import org.glavo.purefx.internal.glass.web.net.WebServer;
import org.glavo.purefx.internal.glass.web.net.WebSocketPeer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.Socket;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@Timeout(20)
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class WebServerTest {
    private static final String PREFIX = "purefx.web.bound.";
    private static final WebServer.Listener ECHO = new WebServer.Listener() {
        @Override public void onOpen(WebSocketPeer peer) {}
        @Override public void onClose(WebSocketPeer peer) {}
        @Override public void onText(WebSocketPeer peer, String text) { peer.sendText(text); }
        @Override public void onBinary(WebSocketPeer peer, byte[] bytes) { peer.sendBinary(bytes); }
    };

    @Test
    void defaultSettingsAndEnvironmentOverrides() {
        var properties = new Properties();
        var defaults = WebConfig.load(properties, Map.of());
        assertEquals("127.0.0.1", defaults.host());
        assertEquals(0, defaults.port());
        assertTrue(defaults.requireToken());
        assertFalse(defaults.openBrowser());
        var environment = Map.of("PUREFX_WEB_HOST", "0.0.0.0", "PUREFX_WEB_PORT", "8080",
                "PUREFX_WEB_QUIET", "true", "PUREFX_WEB_AUTH", "none", "PUREFX_WEB_OPEN_BROWSER", "true",
                "PUREFX_WEB_ENDPOINT_FILE", "app.properties", "PUREFX_WEB_SOCKET", "app.sock");
        var configured = WebConfig.load(properties, environment);
        assertEquals("0.0.0.0", configured.host());
        assertEquals(8080, configured.port());
        assertEquals(Path.of("app.properties").toAbsolutePath(), configured.endpointFile());
        assertEquals(Path.of("app.sock").toAbsolutePath(), configured.socket());
        assertFalse(configured.requireToken());
        assertTrue(configured.quiet());
        assertTrue(configured.openBrowser());
        properties.setProperty("purefx.web.port", "8123");
        properties.setProperty("purefx.web.auth", "token");
        properties.setProperty("purefx.web.socket", "");
        var overrides = WebConfig.load(properties, environment);
        assertEquals(8123, overrides.port());
        assertTrue(overrides.requireToken());
        assertNull(overrides.socket());
        properties.setProperty("purefx.web.auth", "invalid");
        assertThrows(IllegalArgumentException.class, () -> WebConfig.load(properties, environment));
        properties.setProperty("purefx.web.auth", "none");
        properties.setProperty("purefx.web.port", "65536");
        assertThrows(IllegalArgumentException.class, () -> WebConfig.load(properties, environment));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_ERR)
    void publishesEndpointAndRemovesItOnClose(@TempDir Path directory) throws IOException {
        var path = directory.resolve("web.properties");
        var config = new WebConfig("127.0.0.1", 0, null, true, true, path, false);
        var output = new ByteArrayOutputStream();
        var previous = System.err;
        try (var server = new WebServer(config, ECHO)) {
            try {
                System.setErr(new PrintStream(output));
                server.start();
            } finally {
                System.setErr(previous);
            }
            assertFalse(output.toString(UTF_8).contains("PureFX Web host listening"));
            var values = new Properties();
            try (var input = Files.newInputStream(path)) {
                values.load(input);
            }
            assertEquals(6, values.size());
            values.forEach((name, value) -> assertEquals(value, System.getProperty(PREFIX + name)));
            assertEquals("127.0.0.1", values.getProperty("host"));
            assertTrue(port() > 0);
            assertEquals("", values.getProperty("socket"));
            assertTrue(values.getProperty("token").length() >= 32);
            assertEquals("http://127.0.0.1:" + port() + "/?token=" + token(), values.getProperty("url"));
            assertEquals(values.getProperty("url"), values.getProperty("urls"));
            try (var entries = Files.list(directory)) {
                assertEquals(List.of(path), entries.toList());
            }
        }
        assertFalse(Files.exists(path));
        assertCleared();
    }

    @Test
    void failedPublicationDoesNotLeakProperties(@TempDir Path directory) {
        var file = directory.resolve("missing/endpoint.properties");
        var config = new WebConfig("127.0.0.1", 0, null, true, true, file, false);
        try (var server = new WebServer(config, ECHO)) {
            assertThrows(IOException.class, server::start);
        }
        assertFalse(Files.exists(file));
        assertCleared();
    }

    @Test
    @ResourceLock(Resources.SYSTEM_ERR)
    void wildcardBannerAndExplicitUnauthenticatedMode() throws IOException {
        var config = new WebConfig("0.0.0.0", 0, null, false, false, null, false);
        var output = new ByteArrayOutputStream();
        var previous = System.err;
        try (var server = new WebServer(config, ECHO)) {
            try {
                System.setErr(new PrintStream(output));
                server.start();
            } finally {
                System.setErr(previous);
            }
            assertEquals("", token());
            assertTrue(output.toString(UTF_8).contains("Local:   http://127.0.0.1:" + port() + "/"));
            for (String url : System.getProperty(PREFIX + "urls").split(",")) {
                assertTrue(output.toString(UTF_8).contains(url));
            }
            assertStatus(101, "/ws", origin());
            assertStatus(403, "/ws", "http://example.org");
        }
        assertCleared();
    }

    @Test
    void rejectsMissingCredentialsAndForeignOrigins() throws IOException {
        try (var server = new WebServer(new WebConfig("127.0.0.1", 0, null, true, true, null, false), ECHO)) {
            server.start();
            assertStatus(401, "/ws", origin());
            assertStatus(401, "/ws?token=invalid", origin());
            String path = "/ws?token=" + token();
            assertStatus(403, path, "");
            assertStatus(403, path, "null");
            assertStatus(403, path, "http://example.org");
            assertStatus(404, "/../module-info.class", origin());
            assertStatus(101, path, origin());
        }
    }

    @Test
    void supportsFragmentedUtf8BinaryAndControlFrames() throws IOException {
        try (var server = new WebServer(new WebConfig("127.0.0.1", 0, null, true, true, null, false), ECHO)) {
            server.start();
            try (var socket = connect()) {
                var input = upgrade(socket, "/ws?token=" + token(), origin(), 101);
                var output = new DataOutputStream(socket.getOutputStream());
                send(output, 0x01, new byte[]{(byte) 0xE2});
                send(output, 0x89, new byte[]{7});
                assertArrayEquals(new byte[]{7}, receive(input, 10));
                send(output, 0x80, new byte[]{(byte) 0x82, (byte) 0xAC});
                var data = new byte[70000];
                data[0] = 1;
                data[data.length - 1] = 2;
                send(output, 0x82, data);
                assertArrayEquals("\u20ac".getBytes(UTF_8), receive(input, 1));
                assertArrayEquals(data, receive(input, 2));
                send(output, 0x88, new byte[]{3, (byte) 232});
                assertArrayEquals(new byte[]{3, (byte) 232}, receive(input, 8));
            }
        }
    }

    @Test
    void unixDomainSocketLeavesNoStaleEndpoint(@TempDir Path directory) throws IOException {
        Path path = directory.resolve("web.sock");
        assumeTrue(path.toString().getBytes(UTF_8).length < 100);
        var config = new WebConfig("127.0.0.1", 0, path, false, true, null, false);
        try (var server = new WebServer(config, ECHO)) {
            try {
                server.start();
            } catch (UnsupportedOperationException unsupported) {
                assumeTrue(false, "Unix domain sockets are unavailable");
            }
            assertEquals(path.toString(), System.getProperty(PREFIX + "socket"));
            assertEquals("", System.getProperty(PREFIX + "port"));
            try (var channel = SocketChannel.open(UnixDomainSocketAddress.of(path))) {
                var request = US_ASCII.encode("GET /missing HTTP/1.1\r\nHost: example.org\r\n\r\n");
                while (request.hasRemaining()) channel.write(request);
                var response = ByteBuffer.allocate(12);
                while (response.hasRemaining()) assertTrue(channel.read(response) > 0);
                assertEquals("HTTP/1.1 404", US_ASCII.decode(response.flip()).toString());
            }
        }
        assertFalse(Files.exists(path));
        assertCleared();
    }

    private static void assertCleared() {
        for (String field : List.of("host", "port", "socket", "url", "urls", "token")) {
            assertNull(System.getProperty(PREFIX + field));
        }
    }

    private static int port() {
        return Integer.parseInt(System.getProperty(PREFIX + "port"));
    }

    private static String token() {
        return System.getProperty(PREFIX + "token");
    }

    private static String origin() {
        return "http://127.0.0.1:" + port();
    }

    private static Socket connect() throws IOException {
        var socket = new Socket("127.0.0.1", port());
        socket.setSoTimeout(5000);
        return socket;
    }

    private static void assertStatus(int status, String path, String origin) throws IOException {
        try (var socket = connect()) {
            upgrade(socket, path, origin, status);
        }
    }

    private static DataInputStream upgrade(Socket socket, String path, String origin, int status) throws IOException {
        String request = "GET " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port() + "\r\n"
                + "Connection: keep-alive, Upgrade\r\nUpgrade: websocket\r\n"
                + "Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n"
                + (origin.isEmpty() ? "" : "Origin: " + origin + "\r\n") + "\r\n";
        socket.getOutputStream().write(request.getBytes(US_ASCII));
        var input = new DataInputStream(socket.getInputStream());
        var header = new StringBuilder();
        do {
            header.append((char) input.readUnsignedByte());
        } while (!header.toString().endsWith("\r\n\r\n"));
        assertTrue(header.toString().startsWith("HTTP/1.1 " + status + " "), header::toString);
        if (status == 101) assertTrue(header.toString().contains("Sec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo="));
        return input;
    }

    private static void send(DataOutputStream output, int first, byte[] payload) throws IOException {
        output.writeByte(first);
        if (payload.length < 126) {
            output.writeByte(payload.length | 0x80);
        } else {
            output.writeByte(0xFF);
            output.writeLong(payload.length);
        }
        output.writeInt(0x55555555);
        byte[] masked = payload.clone();
        for (int i = 0; i < masked.length; i++) masked[i] ^= 0x55;
        output.write(masked);
    }

    private static byte[] receive(DataInputStream input, int opcode) throws IOException {
        assertEquals(0x80 | opcode, input.readUnsignedByte());
        int length = input.readUnsignedByte();
        if (length == 126) length = input.readUnsignedShort();
        else if (length == 127) length = Math.toIntExact(input.readLong());
        return input.readNBytes(length);
    }
}
