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

import java.util.Locale;
import java.util.ServiceLoader;
import java.util.stream.Stream;

/// Optional engines are discovered without initializing their native libraries.
public interface PureWebEngineProvider {
    String id();

    boolean available();

    default boolean nativeChild() {
        return false;
    }

    default boolean needsWindow() {
        return false;
    }

    WebViewEngine create(WebViewConfig config, WebViewHostCallbacks host);

    static PureWebEngineProvider select() {
        String requested = System.getProperty("purefx.web.backend", "auto").strip().toLowerCase(Locale.ROOT);
        var iframe = new WebIframeProvider();
        if ((requested.equals("auto") || requested.equals("iframe")) && iframe.available())
            return iframe;
        Stream<PureWebEngineProvider> builtins = Stream.concat(
                Stream.of(new org.glavo.purefx.internal.web.jcef.JCEFProvider()),
                org.glavo.purefx.internal.web.system.SystemProvider.providers());
        var extensions = ServiceLoader.load(PureWebEngineProvider.class).stream().map(ServiceLoader.Provider::get);
        return Stream.concat(builtins, extensions)
                .filter(p -> requested.equals("auto") || p.id().equals(requested))
                .filter(PureWebEngineProvider::available)
                .findFirst().orElseThrow(() -> new UnsupportedOperationException(
                        "No available WebView backend for purefx.web.backend=" + requested
                                + ". Install a system WebView or supply JCEF. Wayland requires JCEF or XWayland."));
    }
}
