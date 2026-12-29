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

import com.sun.prism.GraphicsPipeline;
import org.glavo.purefx.internal.prism.gpu.WebGL2Pipeline;
import org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Provider;
import org.glavo.purefx.internal.glass.web.net.JsonCodec;
import org.glavo.purefx.internal.glass.web.bridge.WebBridge;
import org.glavo.purefx.internal.glass.web.net.WebServer;
import org.glavo.purefx.internal.glass.web.net.WebSocketPeer;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/// Membership and input dispatch are confined to the Glass thread.
final class WebSessionManager implements WebServer.Listener {
    private final WebPlatformHost host;
    private final WebGraphics graphics;
    private final Map<WebSocketPeer, Map<String, Object>> members = new LinkedHashMap<>();
    private final AtomicInteger pending = new AtomicInteger();
    private volatile WebSocketPeer controller;

    WebSessionManager(WebPlatformHost host) {
        this.host = host;
        graphics = new WebGraphics(host);
    }

    @Override
    public void onOpen(WebSocketPeer peer) {
        send(peer, Map.of("type", "init", "webgl2", GraphicsPipeline.getPipeline() instanceof WebGL2Pipeline web
                && web.isHardwareAccelerated()));
    }

    @Override
    public void onText(WebSocketPeer peer, String text) {
        Map<String, Object> event;
        try {
            event = JsonCodec.parseObject(text);
        } catch (IllegalArgumentException failure) {
            peer.close();
            return;
        }
        if (pending.incrementAndGet() > 4096) {
            pending.decrementAndGet();
            peer.close();
            return;
        }
        host.eventLoop().post(() -> {
            pending.decrementAndGet();
            try {
                dispatch(peer, event);
            } catch (IllegalArgumentException | ClassCastException failure) {
                peer.close();
            }
        });
    }

    private void dispatch(WebSocketPeer peer, Map<String, Object> event) {
        String type = (String) event.getOrDefault("type", "");
        if ("hello".equals(type)) {
            if (members.containsKey(peer))
                return;
            boolean gpu = false;
            if (GraphicsPipeline.getPipeline() instanceof WebGL2Pipeline pipeline) {
                if (!pipeline.select(Boolean.TRUE.equals(event.get("webgl2")))) {
                    send(peer, Map.of("type", "error", "message", "This application requires WebGL 2."));
                    return;
                }
                gpu = pipeline.isHardwareAccelerated();
            }
            members.put(peer, event);
            if (controller == null)
                activate(peer);
            else
                send(peer, Map.of("type", "role", "active", false));
            for (var window : List.copyOf(host.windows.values())) {
                send(peer, window.state());
                window.frames.attach(peer);
                window.accessibility.attach();
            }
            if (peer == controller)
                WebBridge.reset();
            if (gpu) {
                graphics.add(peer);
                WebGL2Provider.setTransport(graphics);
            }
            if (GraphicsPipeline.getPipeline() instanceof WebGL2Pipeline)
                graphics.replay();
            return;
        }
        if (!members.containsKey(peer))
            return;
        int id = WebInput.integer(event, "id");
        var window = host.windows.get(id);
        if ("ack".equals(type)) {
            if (window != null)
                window.frames.ack(peer, WebInput.integer(event, "sequence"));
            return;
        }
        if ("gpuAck".equals(type)) {
            graphics.acknowledge(peer, WebInput.integer(event, "sequence"));
            return;
        }
        if ("restore".equals(type)) {
            graphics.restore(peer);
            return;
        }
        if (peer != controller)
            return;
        if ("iframeMessage".equals(type)) {
            WebBridge.receive(event);
            return;
        }
        if ("appearance".equals(type)) {
            host.appearance(event);
            return;
        }
        if ("viewport".equals(type)) {
            host.viewport(event);
            return;
        }
        if (window != null && window.acceptsInput())
            WebInput.handle(window, type, event);
    }

    private void activate(WebSocketPeer peer) {
        controller = peer;
        send(peer, Map.of("type", "role", "active", true));
        host.viewport(members.get(peer));
        host.appearance(members.get(peer));
        if (host.focused != null)
            host.focused.editor.synchronize();
        if (host.focused != null)
            send(peer, Map.of("type", "focus", "id", host.focused.id));
    }

    boolean online() {
        return controller != null;
    }

    boolean controls(WebSocketPeer peer) {
        return peer == controller;
    }

    void audio(byte[] frame) {
        var peer = controller;
        if (peer != null)
            peer.sendBinary(frame);
    }

    void control(Map<String, ?> message) {
        var peer = controller;
        if (peer != null)
            send(peer, message);
    }

    void attach(WebFrames frames) {
        members.keySet().forEach(frames::attach);
    }

    void send(Map<String, ?> message) {
        if (members.isEmpty())
            return;
        String text = JsonCodec.stringify(message);
        members.keySet().forEach(peer -> peer.sendText(text));
    }

    private static void send(WebSocketPeer peer, Map<String, ?> message) {
        peer.sendText(JsonCodec.stringify(message));
    }

    @Override
    public void onBinary(WebSocketPeer peer, byte[] data) {
        if (data.length > 0 && data[0] == 'F')
            host.dialogs.receive(peer, data);
        else if (data.length > 0 && data[0] == 'B')
            graphics.receive(peer, data);
    }

    @Override
    public void onClose(WebSocketPeer peer) {
        graphics.remove(peer);
        host.eventLoop().post(() -> {
            if (members.remove(peer) == null)
                return;
            for (var window : host.windows.values())
                window.frames.detach(peer);
            // A queued hello may have registered the peer after the socket closed.
            graphics.remove(peer);
            if (controller == peer) {
                controller = null;
                host.dialogs.cancel();
                if (members.isEmpty())
                    host.windows.values().forEach(window -> window.accessibility.detach());
                if (!members.isEmpty()) {
                    activate(members.keySet().iterator().next());
                    WebBridge.reset();
                }
            }
        });
    }
}
