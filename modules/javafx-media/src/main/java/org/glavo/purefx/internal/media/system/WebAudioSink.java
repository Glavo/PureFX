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

package org.glavo.purefx.internal.media.system;

import org.glavo.purefx.internal.glass.web.bridge.WebBridge;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/// Each player has a separate Web Audio queue, paced even when no browser is connected.
final class WebAudioSink implements PureAudioSink {
    private static final AtomicInteger ids = new AtomicInteger();
    private final int id = ids.incrementAndGet();
    private final int sampleRate;
    private final int channels;
    private long deadline;
    private boolean closed;

    WebAudioSink(int sampleRate, int channels) {
        this.sampleRate = sampleRate;
        this.channels = channels;
    }

    private ByteBuffer packet(int samples) {
        return ByteBuffer.allocate(12 + Math.multiplyExact(samples, Float.BYTES))
                .order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 'A').put((byte) channels).putShort((short) 0)
                .putInt(sampleRate).putInt(id);
    }

    @Override
    public void write(float[] interleaved, int offset, int frameCount) {
        if (frameCount <= 0)
            return;
        long remaining;
        synchronized (this) {
            if (closed)
                return;
            int samples = Math.multiplyExact(frameCount, channels);
            var frame = packet(samples);
            frame.asFloatBuffer().put(interleaved, offset, samples);
            WebBridge.audio(frame.array());

            long now = System.nanoTime();
            if (deadline == 0 || now - deadline > 100_000_000L)
                deadline = now;
            deadline += frameCount * 1_000_000_000L / sampleRate;
            remaining = deadline - now;
        }
        try {
            TimeUnit.NANOSECONDS.sleep(remaining);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public double latencySeconds() {
        return 0.05;
    }

    @Override
    public synchronized void flush() {
        if (!closed && deadline != 0) {
            WebBridge.audio(packet(0).array());
            deadline = 0;
        }
    }

    @Override
    public void pause() {
        flush();
    }

    @Override
    public synchronized void close() {
        closed = true;
    }
}
