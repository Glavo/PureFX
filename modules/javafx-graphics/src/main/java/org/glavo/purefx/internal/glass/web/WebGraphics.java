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

import org.glavo.purefx.internal.glass.web.net.WebSocketPeer;
import org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Provider;
import org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Transport;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.concurrent.*;

/// Writes never wait on socket I/O. Readback responses bypass the Glass queue.
final class WebGraphics implements WebGL2Transport {
    private static final class Client {
        int sent, confirmed;
        boolean waiting = true;
        boolean behind;
    }

    private record Request(WebSocketPeer peer, int id, int length, CompletableFuture<byte[]> response) {}

    private final WebPlatformHost host;
    private final Map<WebSocketPeer, Client> clients = new LinkedHashMap<>();
    private final LinkedHashSet<Integer> deferred = new LinkedHashSet<>();
    private volatile Request request;

    WebGraphics(WebPlatformHost host) {
        this.host = host;
    }

    synchronized void add(WebSocketPeer peer) {
        clients.put(peer, new Client());
    }

    synchronized void restore(WebSocketPeer peer) {
        if (clients.replace(peer, new Client()) != null)
            replay();
    }

    synchronized void remove(WebSocketPeer peer) {
        clients.remove(peer);
        disconnected(peer);
    }

    private void disconnected(WebSocketPeer peer) {
        Request current = request;
        if (current != null && current.peer == peer)
            current.response.completeExceptionally(new IllegalStateException("WebGL 2 browser disconnected"));
    }

    // Skip the paint before it mutates GPU resources. Dropping a completed
    // command batch would require a full session reset on the next animation pulse.
    @Override
    public synchronized boolean deferFrame(long window) {
        if (clients.isEmpty())
            return false;
        for (var client : clients.values()) {
            if (!client.behind && client.sent - client.confirmed < 2) {
                deferred.remove((int) window);
                return false;
            }
        }
        deferred.add((int) window);
        return true;
    }

    synchronized void replay() {
        deferred.clear();
        WebGL2Provider.requestReplay();
        host.eventLoop().post(() -> {
            for (var window : java.util.List.copyOf(host.windows.values())) {
                if (window.listener != null)
                    window.listener.onPaintRequested();
            }
        });
    }

    synchronized void acknowledge(WebSocketPeer peer, int sequence) {
        var client = clients.get(peer);
        if (client == null || sequence != client.confirmed + 1 || sequence > client.sent)
            return;
        client.confirmed++;
        if (client.behind && client.confirmed == client.sent) {
            client.behind = false;
            client.waiting = true;
            replay();
        } else if (!client.behind && !deferred.isEmpty()) {
            var pending = java.util.List.copyOf(deferred);
            deferred.clear();
            host.eventLoop().post(() -> {
                for (int id : pending) {
                    var window = host.windows.get(id);
                    if (window != null && window.listener != null)
                        window.listener.onPaintRequested();
                }
            });
        }
    }

    @Override
    public synchronized boolean connected() {
        return !clients.isEmpty();
    }

    @Override public void present(byte[] packet) { publish(packet, true); }
    @Override public void send(byte[] packet) { publish(packet, false); }

    private synchronized void publish(byte[] packet, boolean frame) {
        clients.forEach((peer, client) -> {
            if (client.behind)
                return;
            if (frame && client.sent - client.confirmed >= 2) {
                client.behind = true;
                return;
            }
            if (packet[1] == 0)
                client.waiting = false;
            if (!client.waiting && peer.sendBinary(packet) && frame)
                client.sent++;
        });
    }

    @Override
    public byte[] readback(byte[] packet, int requestId, int expectedLength) {
        Request current;
        synchronized (this) {
            var peer = clients.entrySet().stream().filter(entry -> !entry.getValue().behind
                    && (!entry.getValue().waiting || packet[1] == 0)).map(Map.Entry::getKey).findFirst()
                    .orElseThrow(() -> new IllegalStateException("No synchronized WebGL 2 browser for readback"));
            request = current = new Request(peer, requestId, expectedLength, new CompletableFuture<>());
            clients.forEach((target, client) -> {
                if (!client.behind && (!client.waiting || packet[1] == 0)) {
                    client.waiting = false;
                    if (!target.sendBinary(packet) && target == peer)
                        disconnected(peer);
                }
            });
        }
        try {
            return current.response.get(5, TimeUnit.SECONDS);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted WebGL 2 readback", failure);
        } catch (TimeoutException | ExecutionException failure) {
            throw new IllegalStateException("WebGL 2 readback failed or timed out", failure);
        } finally {
            request = null;
        }
    }

    void receive(WebSocketPeer peer, byte[] bytes) {
        Request current = request;
        if (current != null && current.peer == peer && bytes.length == current.length + 5
                && ByteBuffer.wrap(bytes).getInt(1) == current.id)
            current.response.complete(Arrays.copyOfRange(bytes, 5, bytes.length));
    }
}
