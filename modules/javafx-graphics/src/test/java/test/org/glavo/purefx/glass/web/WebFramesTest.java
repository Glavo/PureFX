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

import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.web.WebFrames;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class WebFramesTest {
    private static void submit(WebFrames frames, IntRect damage) {
        try (var frame = frames.acquireFrame(16, 12)) {
            assertNotNull(frame);
            frame.pixels().fill((byte) 255);
            frame.present(damage);
            assertThrows(IllegalStateException.class, frame::present);
        }
    }

    private static IntRect tile(LinkedBlockingQueue<byte[]> output, int sequence) throws InterruptedException {
        var packet = ByteBuffer.wrap(output.take());
        assertEquals('R', packet.get());
        assertEquals(7, packet.getInt());
        assertEquals(sequence, packet.getInt());
        assertEquals(16, packet.getInt());
        assertEquals(12, packet.getInt());
        int x = packet.getInt(), y = packet.getInt();
        assertEquals(0x89504e470d0a1a0aL, packet.getLong());
        assertEquals(13, packet.getInt());
        assertEquals(0x49484452, packet.getInt());
        return new IntRect(x, y, packet.getInt(), packet.getInt());
    }

    @Test
    void boundsUnacknowledgedFramesAndCoalescesDamagePerObserver() throws InterruptedException {
        var frames = new WebFrames(7);
        var slow = new LinkedBlockingQueue<byte[]>();
        var late = new LinkedBlockingQueue<byte[]>();
        var all = new IntRect(0, 0, 16, 12);
        var a = new IntRect(2, 3, 4, 5);
        var b = new IntRect(7, 1, 3, 6);
        frames.attach("slow", slow::add);
        submit(frames, null);
        assertEquals(all, tile(slow, 1));
        submit(frames, a);
        assertEquals(a, tile(slow, 2));
        submit(frames, a);
        submit(frames, b);
        frames.ack("slow", 999);
        frames.attach("late", late::add);
        assertEquals(all, tile(late, 1));
        assertNull(slow.poll(100, TimeUnit.MILLISECONDS));
        frames.ack("slow", 1);
        assertEquals(a.union(b), tile(slow, 3));
    }
}
