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

package org.glavo.purefx.internal.web.system;

import java.util.concurrent.Executor;
import java.util.stream.Stream;
import javafx.application.Platform;
import org.glavo.purefx.internal.interop.NativeViewHost;
import org.glavo.purefx.internal.web.*;

public record SystemProvider(String id) implements PureWebEngineProvider {
    private static final Executor FX = Platform::runLater;

    public static Stream<PureWebEngineProvider> providers() {
        return switch (NativeViewHost.platform()) {
            case "win32" -> Stream.of(new SystemProvider("webview2-osr"), new SystemProvider("webview2"));
            case "macos" -> Stream.of(new SystemProvider("wkwebview"));
            case "xdg-x11" -> Stream.of(new SystemProvider("webkitgtk"));
            default -> Stream.empty();
        };
    }

    @Override
    public boolean needsWindow() {
        return true;
    }

    @Override
    public boolean nativeChild() {
        return !id.equals("webview2-osr");
    }

    @Override
    public boolean available() {
        try {
            return switch (id) {
                case "webview2-osr" -> (NativeViewHost.isD3D11()
                        || "webview2-osr".equalsIgnoreCase(System.getProperty("purefx.web.backend")))
                        && WebView2Locator.locateRuntime() != null && WebView2Capture.supported();
                case "webview2" -> WebView2Locator.locateRuntime() != null;
                case "wkwebview" -> WkWebViewEngine.isAvailable();
                case "webkitgtk" -> WebKitGtkEngine.available();
                default -> false;
            };
        } catch (RuntimeException | LinkageError unavailable) {
            System.getLogger("javafx.web").log(System.Logger.Level.DEBUG, id, unavailable);
            return false;
        }
    }

    @Override
    public WebViewEngine create(WebViewConfig config, WebViewHostCallbacks host) {
        return switch (id) {
            case "webview2-osr" -> new WebView2Offscreen(config, host);
            case "webview2" -> new WebView2Engine.Native(config, host);
            case "wkwebview" -> new WkWebViewEngine(config, host);
            case "webkitgtk" -> new WebKitGtkEngine(config, host, FX);
            default -> throw new UnsupportedOperationException(id);
        };
    }
}
