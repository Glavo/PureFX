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

package test.web;

import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import org.glavo.purefx.internal.web.*;

public final class MockOsrWebEngine implements WebViewEngine {
    public static final class Provider implements PureWebEngineProvider {
        @Override public String id() { return "mock"; }
        @Override public boolean available() { return true; }
        @Override public WebViewEngine create(WebViewConfig config, WebViewHostCallbacks host) {
            return new MockOsrWebEngine(host);
        }
    }

    private final WebViewHostCallbacks host;
    private String content;

    MockOsrWebEngine(WebViewHostCallbacks host) { this.host = host; }

    @Override public void loadUrl(String url) {
        host.onStateChanged(new WebViewState(url, "", true, 0, false, false));
        if (url.equals("mock:fail")) {
            host.onFailure(new IllegalStateException("Load failed"));
            return;
        }
        host.onFrame(1, 1, ByteBuffer.wrap(new byte[]{0, 0, -1, -1}), null);
        host.onStateChanged(new WebViewState(url, "Loaded", false, 1, false, false));
    }

    @Override public void loadHtml(String html, String base) {
        content = html;
        loadUrl("");
    }

    @Override public CompletableFuture<String> evaluateJs(String script) {
        if (script.contains("neverResolve")) return new CompletableFuture<>();
        String result = script.contains("outerHTML") ? "s" + content : "d42";
        return CompletableFuture.supplyAsync(() -> WebViewBridgeScripts.escapeJsString(result));
    }

    @Override public void postMessage(String channel, String payload) { host.onMessageFromJs(channel, payload); }
    @Override public void setFocused(boolean focused) {}
    @Override public void resize(float width, float height, float scale) {}
    @Override public void close() {}
    @Override public void reload() {}
    @Override public void stop() {}
    @Override public void goBack() {}
    @Override public void goForward() {}
}
