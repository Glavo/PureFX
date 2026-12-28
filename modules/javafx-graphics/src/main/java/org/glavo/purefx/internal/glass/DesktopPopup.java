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

package org.glavo.purefx.internal.glass;

import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.surface.*;

/// Glass sets the final popup anchor after creating the window. Delay mapping until it is known.
final class DesktopPopup implements WindowSurface, WindowPlacementCapability {
    private static long nextID;
    private final long id = --nextID;
    private final PureGlassWindow owner;
    private Rect bounds = new Rect(0, 0, 1, 1);
    private SurfaceEventListener listener;
    private PopupSurface popup;
    private long generation;
    private boolean closed;

    DesktopPopup(PureGlassWindow owner) {
        while (owner.surface instanceof DesktopPopup parent)
            owner = parent.owner;
        this.owner = owner;
    }

    private PopupAnchor anchor() {
        var screen = owner.getScreen();
        float x = bounds.x() - screen.fromPlatformX(owner.getX()) - owner.clientX() / owner.getPlatformScaleX();
        float y = bounds.y() - screen.fromPlatformY(owner.getY()) - owner.clientY() / owner.getPlatformScaleY();
        return new PopupAnchor(new Rect(x, y - 1, 1, 1), new Point(0, 0), PopupFlipRule.NONE);
    }

    @Override
    public Rect screenBounds() {
        return bounds;
    }

    @Override
    public void setScreenBounds(Rect value) {
        if (bounds.equals(value))
            return;
        bounds = value;
        if (popup != null)
            popup.reposition(anchor(), bounds.size());
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible && popup == null && !closed) {
            popup = owner.surface.createPopup(anchor(), bounds.size());
            generation++;
            popup.setEventListener(listener);
        } else if (!visible && popup != null) {
            if (popup.lifecycleState() != SurfaceLifecycleState.CLOSED) {
                popup.setEventListener(null);
                popup.close();
            }
            popup = null;
        }
    }

    @Override
    public <C> C queryCapability(Class<C> type) {
        if (type == WindowPlacementCapability.class)
            return type.cast(this);
        return popup == null ? null : popup.queryCapability(type);
    }

    @Override
    public void setEventListener(SurfaceEventListener value) {
        listener = value;
        if (popup != null)
            popup.setEventListener(value);
    }

    @Override
    public SurfaceMetrics metrics() {
        if (popup != null)
            return popup.metrics();
        float scale = owner.getPlatformScaleX();
        return new SurfaceMetrics(bounds.size(), new IntSize(Math.round(bounds.width() * scale),
                Math.round(bounds.height() * scale)), scale, Rect.EMPTY);
    }

    @Override
    public SurfaceLifecycleState lifecycleState() {
        if (closed)
            return SurfaceLifecycleState.CLOSED;
        return popup == null ? SurfaceLifecycleState.OCCLUDED : popup.lifecycleState();
    }

    @Override
    public long surfaceID() {
        return id;
    }

    @Override
    public long surfaceGeneration() {
        return generation;
    }

    @Override
    public void setTitle(String title) {}

    @Override
    public void requestWakeup() {
        if (popup != null)
            popup.requestWakeup();
    }

    @Override
    public void setFramePacing(FramePacingConfig value) {
        if (popup != null)
            popup.setFramePacing(value);
    }

    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return owner.surface.createPopup(anchor, size);
    }

    @Override
    public void close() {
        setVisible(false);
        closed = true;
    }
}
