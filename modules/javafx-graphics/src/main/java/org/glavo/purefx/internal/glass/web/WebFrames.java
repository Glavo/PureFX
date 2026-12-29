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

import org.glavo.purefx.internal.glass.GlassPNG;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.spi.surface.HeapSoftwareFrame;
import org.glavo.purefx.internal.glass.spi.surface.SoftwareFrame;
import org.glavo.purefx.internal.glass.spi.surface.SoftwarePresentCapability;
import org.glavo.purefx.internal.glass.web.net.WebSocketPeer;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.zip.Deflater;

/// Retains a complete image for late joiners. Each observer coalesces damage independently.
public final class WebFrames implements SoftwarePresentCapability {
    private static final AtomicInteger ENCODER_THREADS = new AtomicInteger();
    // Run CPU-bound zlib encoding on bounded daemon platform threads instead of virtual-thread carriers.
    private static final ExecutorService ENCODER = Executors.newFixedThreadPool(
            Math.min(2, Math.max(1, Runtime.getRuntime().availableProcessors())),
            task -> {
                var thread = new Thread(task, "PureFX-Web-Encoder-" + ENCODER_THREADS.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });

    private final int id;
    private final Map<Object, Stream> streams = new HashMap<>();
    private long serial;
    private Image latest;

    private record Image(int width, int height, byte[] pixels) {
        IntRect extent() {
            return new IntRect(0, 0, width, height);
        }
    }

    public WebFrames(int id) {
        this.id = id;
    }

    @Override
    public SoftwareFrame acquireFrame(int width, int height) {
        if (width <= 0 || height <= 0 || (long) width * height > 33554432)
            return null;
        var image = new Image(width, height, new byte[width * height * 4]);
        return new HeapSoftwareFrame(width, height, ++serial, image.pixels, damage -> present(image, damage));
    }

    private synchronized void present(Image image, IntRect damage) {
        boolean resized = latest == null || latest.width != image.width || latest.height != image.height;
        latest = image;
        for (Stream stream : streams.values())
            stream.offer(damage == null || resized ? image.extent() : damage, resized);
    }

    void attach(WebSocketPeer peer) {
        attach(peer, peer::sendBinary);
    }

    public synchronized void attach(Object key, Consumer<byte[]> output) {
        Stream stream = new Stream(output);
        streams.put(key, stream);
        if (latest != null)
            stream.offer(latest.extent(), true);
    }

    public synchronized void ack(Object key, int sequence) {
        var stream = streams.get(key);
        if (stream != null && sequence == stream.confirmed + 1 && sequence <= stream.sent) {
            stream.confirmed++;
            stream.flush();
        }
    }

    synchronized void detach(Object key) {
        streams.remove(key);
    }

    synchronized void close() {
        latest = null;
        streams.clear();
    }

    private final class Stream {
        final Consumer<byte[]> output;
        IntRect pending;
        int sent, confirmed;
        boolean encoding;

        Stream(Consumer<byte[]> output) {
            this.output = output;
        }

        void offer(IntRect damage, boolean reset) {
            if (damage.width() <= 0 || damage.height() <= 0)
                return;
            pending = reset || pending == null ? damage : pending.union(damage);
            flush();
        }

        void flush() {
            if (encoding || pending == null || sent - confirmed >= 2)
                return;
            encoding = true;
            var damage = pending;
            pending = null;
            var image = latest;
            int sequence = ++sent;
            ENCODER.execute(() -> {
                try {
                    byte[] png = encode(image, damage);
                    byte[] packet = ByteBuffer.allocate(25 + png.length).put((byte) 'R').putInt(id).putInt(sequence)
                            .putInt(image.width).putInt(image.height).putInt(damage.x()).putInt(damage.y())
                            .put(png).array();
                    output.accept(packet);
                } finally {
                    synchronized (WebFrames.this) {
                        encoding = false;
                        if (streams.containsValue(this))
                            flush();
                    }
                }
            });
        }
    }

    private static byte[] encode(Image image, IntRect area) {
        byte[] tile = new byte[area.width() * area.height() * 4];
        int stride = area.width() * 4;
        for (int y = 0; y < area.height(); y++)
            System.arraycopy(image.pixels, ((y + area.y()) * image.width + area.x()) * 4, tile, y * stride, stride);
        for (int i = 0; i < tile.length; i += 4) {
            int alpha = tile[i + 3] & 255;
            if (alpha != 0 && alpha != 255) {
                for (int c = i; c < i + 3; c++)
                    tile[c] = (byte) Math.min(255, ((tile[c] & 255) * 255 + alpha / 2) / alpha);
            }
        }
        return GlassPNG.encode(area.width(), area.height(), tile, Deflater.BEST_SPEED);
    }
}
