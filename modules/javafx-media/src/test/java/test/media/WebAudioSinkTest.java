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

package test.media;

import org.glavo.purefx.internal.glass.web.bridge.WebBridge;
import org.glavo.purefx.internal.media.system.PureAudioSink;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class WebAudioSinkTest {
    @Test
    void streamsFloatPcmAndFlushesOnlyTheSelectedPlayer() {
        var frames = new ArrayList<byte[]>();
        String platform = System.setProperty("glass.platform", "web");
        String audio = System.setProperty("purefx.media.audio", "auto");
        WebBridge.install(message -> fail("Unexpected text message"), frames::add);
        try (var player = PureAudioSink.open(48000, 2); var another = PureAudioSink.open(44100, 1)) {
            assertFalse(player.isNullSink());
            player.write(new float[]{1, 2, -0.25f, 0.5f}, 2, 1);
            another.write(new float[]{0.2f}, 0, 1);
            player.flush();
            assertEquals(3, frames.size());
            var samples = ByteBuffer.wrap(frames.getFirst()).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals('A', samples.get());
            assertEquals(2, samples.get());
            assertEquals(48000, samples.getInt(4));
            int stream = samples.getInt(8);
            assertNotEquals(stream, ByteBuffer.wrap(frames.get(1)).order(ByteOrder.LITTLE_ENDIAN).getInt(8));
            assertEquals(-0.25f, samples.getFloat(12));
            assertEquals(0.5f, samples.getFloat(16));
            assertEquals(12, frames.getLast().length);
            assertEquals(stream, ByteBuffer.wrap(frames.getLast()).order(ByteOrder.LITTLE_ENDIAN).getInt(8));
            System.setProperty("purefx.media.audio", "null");
            try (var silent = PureAudioSink.open(48000, 2)) {
                assertTrue(silent.isNullSink());
            }
        } finally {
            WebBridge.close();
            if (platform == null) System.clearProperty("glass.platform");
            else System.setProperty("glass.platform", platform);
            if (audio == null) System.clearProperty("purefx.media.audio");
            else System.setProperty("purefx.media.audio", audio);
        }
    }
}
