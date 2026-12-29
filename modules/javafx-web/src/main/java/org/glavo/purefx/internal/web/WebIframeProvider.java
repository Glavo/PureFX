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

package org.glavo.purefx.internal.web;

import com.sun.javafx.scene.NodeHelper;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.web.WebView;
import org.glavo.purefx.internal.glass.web.bridge.WebBridge;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

final class WebIframeProvider implements PureWebEngineProvider {
    @Override
    public String id() {
        return "iframe";
    }

    @Override
    public boolean available() {
        return "web".equalsIgnoreCase(System.getProperty("glass.platform", "").strip());
    }

    @Override
    public boolean needsWindow() {
        return true;
    }

    @Override
    public WebViewEngine create(WebViewConfig config, WebViewHostCallbacks host) {
        return new Engine(host);
    }

    private static final class Engine implements WebViewEngine {
        private static int nextId;
        private final int id = ++nextId;
        private final WebViewHostCallbacks host;
        private final Map<Integer, CompletableFuture<String>> requests = new ConcurrentHashMap<>();
        private int sequence;
        private int revision;
        private String url;
        private String html;
        private boolean scripts = true;
        private double zoom = 1;
        private Layout layout;
        private boolean loading;

        private record Layout(long window, double x, double y, double width, double height,
                              double zoom, boolean visible, double opacity, Insets clip) {}

        Engine(WebViewHostCallbacks host) {
            this.host = host;
            WebBridge.attach(id, this::receive);
        }

        @Override
        public void sync(WebView view) {
            long window = WebBridge.windowId(view.getScene().getWindow());
            var bounds = view.localToScene(view.getLayoutBounds());
            double left = 0, top = 0, right = view.getScene().getWidth(), bottom = view.getScene().getHeight();
            double opacity = 1;
            for (Node node = view; node != null; node = node.getParent()) {
                opacity *= node.getOpacity();
                if (node.getClip() != null) {
                    var clip = node.localToScene(node.getClip().getBoundsInParent());
                    left = Math.max(left, clip.getMinX());
                    top = Math.max(top, clip.getMinY());
                    right = Math.min(right, clip.getMaxX());
                    bottom = Math.min(bottom, clip.getMaxY());
                }
            }
            var clip = new Insets(Math.max(0, top - bounds.getMinY()), Math.max(0, bounds.getMaxX() - right),
                    Math.max(0, bounds.getMaxY() - bottom), Math.max(0, left - bounds.getMinX()));
            boolean visible = NodeHelper.isTreeVisible(view) && opacity > 0
                    && clip.getLeft() + clip.getRight() < bounds.getWidth()
                    && clip.getTop() + clip.getBottom() < bounds.getHeight();
            var next = new Layout(window, bounds.getMinX(), bounds.getMinY(), bounds.getWidth(), bounds.getHeight(),
                    zoom, visible, opacity, clip);
            if (!next.equals(layout)) {
                boolean create = layout == null || layout.window() != window;
                layout = next;
                publish(create);
            }
        }

        private Map<String, Object> event(String action) {
            var event = new HashMap<String, Object>();
            event.put("type", "iframe");
            event.put("id", id);
            event.put("revision", revision);
            event.put("action", action);
            return event;
        }

        private void publish(boolean navigate) {
            if (layout == null || layout.window() == 0 || url == null)
                return;
            var message = event(navigate ? "load" : "layout");
            message.put("window", layout.window());
            message.put("x", layout.x());
            message.put("y", layout.y());
            message.put("width", layout.width());
            message.put("height", layout.height());
            message.put("zoom", layout.zoom());
            message.put("visible", layout.visible());
            message.put("opacity", layout.opacity());
            var clip = layout.clip();
            message.put("clip", java.util.List.of(clip.getTop(), clip.getRight(), clip.getBottom(), clip.getLeft()));
            if (navigate) {
                message.put("scripts", scripts);
                message.put("url", url);
                if (html != null)
                    message.put("html", html);
            }
            WebBridge.send(message);
        }

        @Override
        public void configure(boolean javaScript, String userAgent, boolean contextMenu, double zoom) {
            this.zoom = zoom > 0 && Double.isFinite(zoom) ? zoom : 1;
            if (scripts != javaScript) {
                scripts = javaScript;
                if (url != null) {
                    cancelRequests();
                    revision++;
                    publish(true);
                }
            }
        }

        @Override
        public void loadUrl(String url) {
            var uri = URI.create(url);
            if (!"about:blank".equals(url) && (uri.getHost() == null
                    || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))))
                throw new IllegalArgumentException("Web iframes require an HTTP or HTTPS URL");
            this.url = url;
            html = null;
            reload();
        }

        @Override
        public void loadHtml(String html, String baseUrl) {
            this.url = "";
            this.html = html;
            reload();
        }

        @Override
        public void reload() {
            cancelRequests();
            revision++;
            loading = true;
            host.onStateChanged(new WebViewState(url, null, true, 0, false, false));
            publish(true);
        }

        private void receive(Map<String, Object> message) {
            if ("reset".equals(message.get("type"))) {
                publish(true);
                return;
            }
            if (!(message.get("revision") instanceof Number rev) || rev.intValue() != revision)
                return;
            switch (String.valueOf(message.get("action"))) {
                case "loaded" -> {
                    if (loading) {
                        loading = false;
                        String title = message.get("title") instanceof String t ? t : null;
                        host.onStateChanged(new WebViewState(url, title, false, 1, false, false));
                    }
                }
                case "message" -> {
                    if (scripts && message.get("channel") instanceof String channel
                            && message.get("payload") instanceof String value)
                        host.onMessageFromJs(channel, value);
                }
                case "result" -> {
                    if (message.get("request") instanceof Number request && message.get("result") instanceof String result) {
                        var future = requests.remove(request.intValue());
                        if (future != null)
                            future.complete(result);
                    }
                }
            }
        }

        @Override
        public CompletableFuture<String> evaluateJs(String script) {
            if (!scripts || html == null || loading || layout == null || layout.window() == 0)
                return CompletableFuture.failedFuture(new UnsupportedOperationException(
                        "Scripts require a loaded inline iframe document"));
            int request = ++sequence;
            var future = new CompletableFuture<String>();
            requests.put(request, future);
            future.whenComplete((value, error) -> requests.remove(request));
            var message = event("evaluate");
            message.put("request", request);
            message.put("script", script);
            WebBridge.send(message);
            return future;
        }

        private void cancelRequests() {
            for (var future : requests.values())
                future.completeExceptionally(new IllegalStateException("Iframe document changed"));
        }

        @Override
        public void postMessage(String channel, String payload) {
            var message = event("message");
            message.put("channel", channel);
            message.put("payload", payload);
            WebBridge.send(message);
        }

        @Override
        public void setFocused(boolean focused) {
            WebBridge.send(event(focused ? "focus" : "blur"));
        }

        @Override
        public void stop() {
            loading = false;
            revision++;
            url = html = null;
            cancelRequests();
            WebBridge.send(event("remove"));
        }

        @Override
        public void close() {
            WebBridge.detach(id);
            stop();
        }

        // WebHistory navigates by reloading entries. Geometry is synchronized after each layout pulse.
        @Override public void goBack() {}
        @Override public void goForward() {}
        @Override public void resize(float width, float height, float scale) {}
    }
}
