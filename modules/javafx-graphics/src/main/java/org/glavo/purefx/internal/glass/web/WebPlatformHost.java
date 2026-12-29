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

import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.spi.surface.WindowSurface;
import org.glavo.purefx.internal.glass.web.net.WebServer;
import org.glavo.purefx.internal.glass.web.bridge.WebBridge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class WebPlatformHost implements PlatformHost, DisplayTopologyCapability, SystemAppearanceCapability {
    private final WebEventLoop loop = new WebEventLoop();
    private final WebServer server;
    final WebSessionManager sessions = new WebSessionManager(this);
    final LinkedHashMap<Integer, WebWindowSurface> windows = new LinkedHashMap<>();
    private int nextId;
    private Runnable topology;
    private SystemAppearance appearance = SystemAppearance.DEFAULT;
    private Consumer<SystemAppearance> preferences;
    final WebClipboard clipboard = new WebClipboard(sessions);
    final WebFileDialogs dialogs = new WebFileDialogs(this);
    WebWindowSurface primary;
    WebWindowSurface focused;
    Rect viewport = new Rect(0, 0, 1024, 768);
    float scale = 1;

    public WebPlatformHost() {
        server = new WebServer(WebConfig.load(), sessions);
        try {
            server.start();
            WebBridge.install(sessions::control, sessions::audio);
        } catch (IOException failure) {
            server.close();
            throw new UncheckedIOException("Cannot start PureFX Web host", failure);
        }
    }

    @Override
    public String name() {
        return "web";
    }

    @Override
    public HostEventLoop eventLoop() {
        return loop;
    }

    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        return new WebWindowSurface(this, descriptor);
    }

    int register(WebWindowSurface window) {
        windows.put(++nextId, window);
        return nextId;
    }

    void restack() {
        int index = 0;
        for (var window : windows.values())
            window.setZOrder(++index);
    }

    void focus(WebWindowSurface next) {
        if (next == focused)
            return;
        var previous = focused;
        focused = next;
        if (previous != null && previous.listener != null)
            previous.listener.onFocusChanged(false);
        if (focused != next)
            return;
        sessions.send(Map.of("type", "focus", "id", next == null ? 0 : next.id));
        if (next != null && next.listener != null)
            next.listener.onFocusChanged(true);
    }

    void viewport(Map<String, Object> message) {
        float factor = Math.clamp(WebInput.number(message, "scale"), 0.5f, 4);
        Rect bounds = new Rect(0, 0, Math.clamp(WebInput.number(message, "width"), 1, 7680 / factor),
                Math.clamp(WebInput.number(message, "height"), 1, 4320 / factor));
        if (bounds.equals(viewport) && factor == scale)
            return;
        viewport = bounds;
        scale = factor;
        if (topology != null)
            topology.run();
        for (var window : List.copyOf(windows.values()))
            window.viewportChanged();
    }

    @Override
    public List<DisplayInfo> displays() {
        return List.of(new DisplayInfo(1, "Browser", true, viewport, viewport,
                new IntRect(0, 0, Math.round(viewport.width() * scale), Math.round(viewport.height() * scale)), scale));
    }

    @Override
    public void setListener(Runnable listener) {
        topology = listener;
    }

    @Override
    public <C> C queryCapability(Class<C> type) {
        if (type.isInstance(clipboard))
            return type.cast(clipboard);
        if (type.isInstance(dialogs))
            return type.cast(dialogs);
        return type.isInstance(this) ? type.cast(this) : null;
    }

    @Override
    public SystemAppearance currentAppearance() {
        return appearance;
    }

    @Override
    public void setListener(Consumer<SystemAppearance> listener) {
        preferences = listener;
    }

    void appearance(Map<String, Object> event) {
        var value = new SystemAppearance(Boolean.TRUE.equals(event.get("dark")) ? ColorScheme.DARK : ColorScheme.LIGHT,
                Boolean.TRUE.equals(event.get("contrast")), Boolean.TRUE.equals(event.get("reduced")));
        if (!value.equals(appearance)) {
            appearance = value;
            if (preferences != null)
                preferences.accept(value);
        }
    }

    @Override
    public void close() {
        loop.requestExit();
        server.close();
        WebBridge.close();
        dialogs.close();
        org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Provider.setTransport(null);
        for (var window : List.copyOf(windows.values()))
            window.close();
    }
}
