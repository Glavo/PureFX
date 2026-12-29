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

import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.*;

import java.util.Locale;
import java.util.Map;

class WebWindowSurface implements WindowSurface, WindowPlacementCapability, NativeHandleCapability,
        CursorCapability, DropTargetCapability {
    final WebPlatformHost host;
    final int id;
    final WebFrames frames;
    final WebAccessibility accessibility = new WebAccessibility(this);
    final WebEditor editor = new WebEditor(this);
    DropTargetHandler drop;
    SurfaceEventListener listener;
    private Rect bounds;
    private Rect restored;
    private String title;
    private String cursor = "default";
    private String lastCursor;
    private final boolean decorated;
    private boolean visible, closed, minimized, maximized, fullscreen, onTop;
    private boolean enabled = true, focusable = true, resizable;
    private int minWidth, minHeight, maxWidth, maxHeight;
    private float opacity = 1;
    private int z;
    private long owner;

    WebWindowSurface(WebPlatformHost host, WindowDescriptor descriptor) {
        this.host = host;
        id = host.register(this);
        frames = new WebFrames(id);
        host.sessions.attach(frames);
        title = descriptor.title();
        decorated = descriptor.decorated();
        resizable = descriptor.resizable();
        Size size = descriptor.initialLogicalSize();
        bounds = new Rect(0, 0, size.width(), size.height());
    }

    @Override
    public <C> C queryCapability(Class<C> type) {
        if (type.isInstance(editor))
            return type.cast(editor);
        if (type.isInstance(accessibility))
            return type.cast(accessibility);
        if (type == SoftwarePresentCapability.class)
            return type.cast(frames);
        return type.isInstance(this) ? type.cast(this) : null;
    }

    @Override public void setDropHandler(DropTargetHandler handler) { drop = handler; }
    @Override public long surfaceID() { return id; }
    @Override public long nativeHandle() { return id; }
    @Override public long surfaceGeneration() { return 1; }
    @Override public boolean supportsIndependentPresentation() { return true; }
    @Override public void setEventListener(SurfaceEventListener listener) { this.listener = listener; }
    @Override public void setFramePacing(FramePacingConfig config) {}
    @Override public void requestWakeup() { host.eventLoop().wakeUp(); }
    @Override public Rect screenBounds() { return bounds; }
    @Override public void setOwner(long owner) { this.owner = owner; }
    @Override public void setFocusable(boolean value) { focusable = value; }
    @Override public void setTitle(String value) { title = value; publish(); }
    @Override public void setAlpha(float value) { opacity = value; publish(); }
    @Override public void setResizable(boolean value) { resizable = value; publish(); }
    @Override public void setEnabled(boolean value) { enabled = value; publish(); }
    @Override public void setAlwaysOnTop(boolean value) { onTop = value; publish(); }

    @Override
    public SurfaceLifecycleState lifecycleState() {
        if (closed)
            return SurfaceLifecycleState.CLOSED;
        return visible && !minimized ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
    }

    @Override
    public SurfaceMetrics metrics() {
        return new SurfaceMetrics(bounds.size(), new IntSize(Math.round(bounds.width() * host.scale),
                Math.round(bounds.height() * host.scale)), host.scale, Rect.EMPTY);
    }

    @Override
    public void setCursor(CursorShape shape) {
        String name = shape.name().toLowerCase(Locale.ROOT);
        String next = name.startsWith("resize_") ? name.substring(7) + "-resize" : name.replace('_', '-');
        if (next.equals(lastCursor))
            return;
        lastCursor = next;
        cursor = next;
        host.sessions.send(Map.of("type", "cursor", "id", id, "cursor", cursor));
    }

    @Override
    public void setSizeLimits(int minW, int minH, int maxW, int maxH) {
        minWidth = minW;
        minHeight = minH;
        maxWidth = maxW;
        maxHeight = maxH;
    }

    @Override
    public void setScreenBounds(Rect requested) {
        if (fillsScreen())
            requested = host.viewport;
        if (requested.equals(bounds))
            return;
        bounds = requested;
        geometryChanged();
    }

    void drag(float x, float y, float width, float height) {
        if (fillsScreen() || this instanceof WebPopupSurface)
            return;
        float w = resizable ? limit(width, minWidth, maxWidth, host.viewport.width()) : bounds.width();
        float h = resizable ? limit(height, minHeight, maxHeight, host.viewport.height()) : bounds.height();
        setScreenBounds(new Rect(Math.clamp(x, 1 - w, host.viewport.width() - 1),
                Math.clamp(y, 30, Math.max(30, host.viewport.height())), w, h));
    }

    private float limit(float size, int min, int max, float available) {
        float upper = max > 0 ? Math.min(max / host.scale, available) : available;
        return Math.clamp(size, Math.min(upper, Math.max(1, min / host.scale)), upper);
    }

    private void geometryChanged() {
        publish();
        if (listener != null)
            listener.onMetricsChanged(metrics());
    }

    private boolean fillsScreen() {
        return host.primary == this || maximized || fullscreen;
    }

    void viewportChanged() {
        if (fillsScreen())
            bounds = host.viewport;
        geometryChanged();
    }

    @Override
    public void setVisible(boolean value) {
        if (closed || visible == value)
            return;
        visible = value;
        if (visible) {
            if (host.primary == null && owner == 0 && !(this instanceof WebPopupSurface)) {
                host.primary = this;
                bounds = host.viewport;
            }
            toFront();
            publish();
            requestFocus();
            accessibility.refresh();
        } else {
            publish();
            relinquishFocus();
        }
    }

    private void relinquishFocus() {
        if (host.focused != this)
            return;
        for (var candidate : host.windows.reversed().values()) {
            if (candidate != this && candidate.acceptsInput() && candidate.focusable) {
                host.focus(candidate);
                return;
            }
        }
        host.focus(null);
    }

    boolean acceptsInput() {
        return visible && !minimized && enabled && !closed && listener != null;
    }

    @Override
    public void requestFocus() {
        if (focusable && acceptsInput()) {
            if (host.primary != this)
                toFront();
            host.focus(this);
        }
    }

    @Override
    public void toFront() {
        if (!closed) {
            host.windows.putLast(id, this);
            host.restack();
        }
    }

    @Override
    public void toBack() {
        if (!closed) {
            host.windows.putFirst(id, this);
            host.restack();
        }
    }

    void setZOrder(int value) {
        if (z != value) {
            z = value;
            publish();
        }
    }

    @Override
    public void setMinimized(boolean value) {
        minimized = value;
        if (listener != null)
            listener.onWindowStateChanged(minimized, maximized);
        publish();
        if (value)
            relinquishFocus();
    }

    @Override
    public void setMaximized(boolean value) {
        maximized = value;
        if (listener != null)
            listener.onWindowStateChanged(minimized, maximized);
        updateExtent();
    }

    @Override
    public void setFullscreen(boolean value) {
        fullscreen = value;
        updateExtent();
    }

    private void updateExtent() {
        if (fillsScreen()) {
            if (restored == null)
                restored = bounds;
            bounds = host.viewport;
        } else if (restored != null) {
            bounds = restored;
            restored = null;
        }
        geometryChanged();
    }

    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new WebPopupSurface(this, anchor, size);
    }

    Map<String, Object> state() {
        int layer = this instanceof WebPopupSurface ? 300000 : host.primary == this ? 0 : onTop ? 200000 : 100000;
        return Map.ofEntries(Map.entry("type", "window"), Map.entry("id", id), Map.entry("title", title),
                Map.entry("main", host.primary == this), Map.entry("visible", visible && !minimized),
                Map.entry("enabled", enabled), Map.entry("opacity", opacity), Map.entry("z", layer + z),
                Map.entry("decorated", decorated && !fillsScreen()), Map.entry("resizable", resizable && !fillsScreen()),
                Map.entry("x", bounds.x()), Map.entry("y", bounds.y()), Map.entry("width", bounds.width()),
                Map.entry("height", bounds.height()), Map.entry("cursor", cursor));
    }

    private void publish() {
        if (!closed)
            host.sessions.send(state());
    }

    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        accessibility.detach();
        frames.close();
        host.windows.remove(id);
        if (host.primary == this)
            host.primary = null;
        relinquishFocus();
        host.sessions.send(Map.of("type", "destroy", "id", id));
    }
}
