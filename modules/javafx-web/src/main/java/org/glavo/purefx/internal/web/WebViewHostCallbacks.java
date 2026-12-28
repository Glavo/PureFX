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

import java.net.URI;
import java.nio.ByteBuffer;
import java.util.Set;
import javafx.geometry.Rectangle2D;

/// Engine callbacks run on the application thread. Pixels are borrowed until the callback returns.
public interface WebViewHostCallbacks {
    void onStateChanged(WebViewState state);

    void onFailure(Throwable error);

    void onMessageFromJs(String channel, String payload);

    String dialog(String kind, String message, String defaultValue);

    void onPopupRequested(URI uri);

    void onFrame(int width, int height, ByteBuffer bgra, Rectangle2D dirty);

    default void onTexture(int width, int height, java.util.function.LongSupplier handle,
            java.util.function.Supplier<ByteBuffer> readback, Runnable release) {
        try {
            onFrame(width, height, readback.get(), null);
        } finally {
            release.run();
        }
    }

    default WebResourceResponse resolveScheme(WebResourceRequest request) {
        return null;
    }

    default Set<String> registeredSchemes() {
        return Set.of();
    }
}
