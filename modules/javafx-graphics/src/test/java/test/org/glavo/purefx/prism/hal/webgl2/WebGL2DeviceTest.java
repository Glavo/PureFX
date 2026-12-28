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

package test.org.glavo.purefx.prism.hal.webgl2;

import org.glavo.purefx.internal.prism.hal.*;
import org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Provider;
import org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Transport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WebGL2DeviceTest {
    private static final class Connection implements WebGL2Transport {
        final List<byte[]> packets = new ArrayList<>();
        boolean online = true;
        int presented;
        byte[] pixels;

        @Override
        public boolean connected() {
            return online;
        }

        @Override
        public void send(byte[] packet) {
            packets.add(packet);
        }

        @Override
        public void present(byte[] packet) {
            presented++;
            WebGL2Transport.super.present(packet);
        }

        @Override
        public byte[] readback(byte[] packet, int requestId, int expectedLength) {
            send(packet);
            assertEquals(1, requestId);
            assertEquals(8, expectedLength);
            return pixels;
        }
    }

    private final Connection connection = new Connection();

    private HALDevice open() {
        WebGL2Provider.setTransport(connection);
        return new WebGL2Provider().createDevice("webgl2", null);
    }

    @AfterEach
    void disconnect() {
        WebGL2Provider.setTransport(null);
    }

    private static void check(ByteBuffer data, int opcode, int... fields) {
        assertEquals(opcode, data.get() & 255);
        for (int expected : fields)
            assertEquals(expected, data.getInt());
    }

    private static byte[] bytes(ByteBuffer data) {
        byte[] bytes = new byte[data.getInt()];
        data.get(bytes);
        return bytes;
    }

    @Test
    void replaysLiveResourcesAndPartialUpdatesInWireOrder() {
        connection.online = false;
        try (var device = open()) {
            assertTrue(device.info().gles());
            device.createBuffer(HALBuffer.Kind.INDEX, 64).close();
            var texture = device.createTexture(HALTexture.Format.BGRA8, 2, 2, false, 1);
            var source = ByteBuffer.wrap(new byte[] { 99, 1, 2, 3, 4, 0, 5, 6, 7, 8 }).position(1);
            texture.upload(1, 0, 1, 2, source, 5);
            assertEquals(1, source.position());
            var vertices = device.createBuffer(HALBuffer.Kind.VERTEX, 8);
            vertices.upload(source.limit(4));
            source.put(1, (byte) 0);
            device.createPipeline("vertex", "fragment", HALPipelineState.Layout.QUAD, List.of("", "tex"));
            var surface = device.createSurface(() -> 0x1_23456789L, 16, 20);
            device.encoder().sync();
            assertTrue(connection.packets.isEmpty());

            connection.online = true;
            for (int frame = 0; frame < 2; frame++) {
                if (frame == 1)
                    WebGL2Provider.requestReplay();
                surface.present(texture, false, 0, 0, 16, 20);
                var data = ByteBuffer.wrap(connection.packets.get(frame));
                check(data, 71);
                check(data, 0);
                check(data, 1, 2, 0, 2, 2);
                check(data, 2, 2, 0, 0, 2, 2);
                assertArrayEquals(new byte[] { 0, 0, 0, 0, 3, 2, 1, 4, 0, 0, 0, 0, 7, 6, 5, 8 }, bytes(data));
                check(data, 3, 3, 0, 8);
                check(data, 4, 3);
                assertArrayEquals(new byte[] { 1, 2, 3 }, bytes(data));
                check(data, 5, 4, 0);
                assertEquals("vertex", new String(bytes(data), StandardCharsets.UTF_8));
                assertEquals("fragment", new String(bytes(data), StandardCharsets.UTF_8));
                assertEquals(2, data.getInt());
                assertEquals(0, bytes(data).length);
                assertEquals("tex", new String(bytes(data), StandardCharsets.UTF_8));
                check(data, 6, 5, 1, 0x23456789, 16, 20);
                check(data, 19, 5, 2);
                assertFalse(data.hasRemaining());
            }
            assertArrayEquals(connection.packets.get(0), connection.packets.get(1));
            vertices.close();
            device.encoder().sync();
            assertEquals(2, connection.presented);
            var deletion = ByteBuffer.wrap(connection.packets.get(2));
            check(deletion, 71);
            check(deletion, 7, 3);
            assertFalse(deletion.hasRemaining());
            assertThrows(IllegalStateException.class, () -> vertices.upload(source));
        }
    }

    @Test
    void roundTripsReadbackWithStrideAndRestoresTheRenderPass() {
        try (var device = open()) {
            var image = device.createTexture(HALTexture.Format.BGRA8, 8, 8, true, 1);
            var encoder = device.encoder();
            encoder.beginRenderPass(image, true);
            encoder.viewport(0, 0, 8, 8);
            encoder.scissor(1, 2, 3, 4);
            encoder.sync();
            WebGL2Provider.requestReplay();
            connection.pixels = new byte[] { 1, 2, 3, 4, 5, 6, 7, 8 };
            var target = ByteBuffer.allocate(12).position(1);
            encoder.readback(image, 0, 1, 1, 2, target, 6);
            assertEquals(1, target.position());
            assertArrayEquals(new byte[] { 0, 3, 2, 1, 4, 0, 0, 7, 6, 5, 8, 0 }, target.array());
            var data = ByteBuffer.wrap(connection.packets.get(1));
            check(data, 71);
            check(data, 0);
            check(data, 1, 1, 0, 8, 8);
            check(data, 8, 1, 1);
            check(data, 10, 0, 0, 8, 8);
            check(data, 11, 1, 2, 3, 4);
            check(data, 20, 1, 1, 0, 1, 1, 2);
            assertFalse(data.hasRemaining());
            connection.online = false;
            var failure = assertThrows(IllegalStateException.class,
                    () -> encoder.readback(image, 0, 0, 1, 1, target, 4));
            assertTrue(failure.getMessage().contains("connected browser"));
        }
    }

    @Test
    void replaysOffscreenContentsButDropsSupersededClearsAndPresentedTargets() {
        connection.online = false;
        try (var device = open()) {
            var image = device.createTexture(HALTexture.Format.BGRA8, 8, 8, true, 1);
            var surface = device.createSurface(() -> 7, 8, 8);
            var encoder = device.encoder();
            encoder.beginRenderPass(image, false);
            encoder.clear(1, 0, 0, 1, false);
            encoder.clear(0, 1, 0, 1, false);
            encoder.endRenderPass();
            encoder.sync();
            assertTrue(connection.packets.isEmpty());

            connection.online = true;
            surface.present(image, false, 0, 0, 8, 8);
            var replay = ByteBuffer.wrap(connection.packets.getFirst());
            check(replay, 71);
            check(replay, 0);
            check(replay, 1, 1, 0, 8, 8);
            check(replay, 6, 2, 0, 7, 8, 8);
            check(replay, 8, 1, 0);
            check(replay, 13, 0, Float.floatToIntBits(1), 0, Float.floatToIntBits(1), 0);
            check(replay, 9);
            check(replay, 19, 2, 1);
            assertFalse(replay.hasRemaining());

            WebGL2Provider.requestReplay();
            encoder.sync();
            var reset = ByteBuffer.wrap(connection.packets.getLast());
            check(reset, 71);
            check(reset, 0);
            check(reset, 1, 1, 0, 8, 8);
            check(reset, 6, 2, 0, 7, 8, 8);
            assertFalse(reset.hasRemaining());
        }
    }

    @Test
    void rejectsMalformedGpuOperations() {
        try (var device = open()) {
            var encoder = device.encoder();
            var image = device.createTexture(HALTexture.Format.R8, 8, 8, false, 1);
            var data = ByteBuffer.allocate(64);
            assertThrows(IllegalArgumentException.class, () -> image.upload(0, 0, 8, 8, data, 7));
            assertThrows(IndexOutOfBoundsException.class, () -> image.upload(1, 1, 8, 8, data, 8));
            assertThrows(IllegalStateException.class, () -> encoder.clear(1, 1, 1, 1, false));
            assertThrows(IllegalArgumentException.class, () -> encoder.readback(image, 0, 0, 8, 8, data, 32));
            assertThrows(IllegalArgumentException.class, () -> device.createBuffer(HALBuffer.Kind.UNIFORM, 8)
                    .upload(data));
        }
    }
}
