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

package org.glavo.purefx.internal.web.jcef;

import org.glavo.purefx.internal.interop.NativeViewHost;
import org.glavo.purefx.internal.web.*;

/// Keep CEF and AWT out of class resolution until the optional runtime is present.
public final class JCEFProvider implements PureWebEngineProvider {
    @Override
    public String id() {
        return "jcef";
    }

    @Override
    public boolean available() {
        if (NativeViewHost.platform().equals("headless")
                || System.getProperty("org.graalvm.nativeimage.imagecode") != null) {
            return false;
        }
        try {
            var loader = getClass().getClassLoader();
            loader.loadClass("java.awt.Component");
            loader.loadClass("org.cef.CefApp");
            loader.loadClass("org.cef.browser.CefRendering$CefRenderingWithHandler");
            return true;
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return false;
        }
    }

    @Override
    public WebViewEngine create(WebViewConfig config, WebViewHostCallbacks host) {
        return new JCEFEngine(config, host);
    }
}
