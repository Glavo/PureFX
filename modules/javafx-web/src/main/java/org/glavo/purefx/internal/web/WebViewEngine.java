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

import java.util.concurrent.CompletableFuture;
import javafx.event.Event;
import javafx.scene.web.WebView;

/// Platform-thread browser engine.
public interface WebViewEngine extends AutoCloseable {
    default void attach(WebView view) {}

    default void attach(org.glavo.purefx.internal.interop.NativeViewHost host) {}

    default void sync(WebView view) {}

    default void input(Event event) {}

    default void configure(boolean javaScript, String userAgent, boolean contextMenu, double zoom) {}

    /// Navigates the current view.
    void loadUrl(String url);

    /// Loads an inline document.
    void loadHtml(String html, String baseUrl);

    /// Refreshes the current entry.
    void reload();

    /// Cancels loading.
    void stop();

    /// Visits the preceding entry.
    void goBack();

    /// Visits the following entry.
    void goForward();

    /// Returns a serialized result when supported.
    CompletableFuture<String> evaluateJs(String script);

    /// Sends an application message.
    void postMessage(String channel, String payload);

    /// Updates keyboard focus.
    void setFocused(boolean focused);

    /// Viewport size in logical units.
    void resize(float width, float height, float scale);

    /// Releases engine resources.
    @Override
    void close();
}
