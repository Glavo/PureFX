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

package org.glavo.purefx.internal.glass.sdl;

import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.host.WindowInitialPlacement;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.List;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.sdl.SDL.*;

class SDLWindow implements WindowSurface, WindowPlacementCapability, SoftwarePresentCapability, CursorCapability {
    private static final long HIDDEN = 0x08;
    private static final long BORDERLESS = 0x10;
    private static final long RESIZABLE = 0x20;
    private static final long HIGH_PIXEL_DENSITY = 0x2000;
    private static final long NOT_FOCUSABLE = 0x80000000L;
    private static final long POPUP_MENU = 0x80000;

    final SDLPlatformHost host;
    final MemorySegment window;
    private final int id;
    private final SDLInput input;
    private final boolean relative;
    private SDLWindow parent;
    private SurfaceEventListener listener;
    private CursorShape cursor = CursorShape.DEFAULT;
    private Rect bounds;
    private SurfaceMetrics metrics;
    private long generation, frameID;
    private boolean visible, minimized, closed;
    private boolean enabled = true;
    private boolean focusable = true;

    SDLWindow(SDLPlatformHost host, WindowDescriptor descriptor) {
        this(host, descriptor, null, 0, 0);
    }

    SDLWindow(SDLPlatformHost host, WindowDescriptor descriptor, SDLWindow owner, int x, int y) {
        this.host = host;
        parent = owner;
        int w = extent(descriptor.initialLogicalSize().width());
        int h = extent(descriptor.initialLogicalSize().height());
        long flags = HIDDEN | HIGH_PIXEL_DENSITY;
        MemorySegment handle = MemorySegment.NULL;
        if (owner != null) {
            handle = SDL_CreatePopupWindow.pointer(owner.window, x, y, w, h, flags | POPUP_MENU);
            focusable = false;
        }
        relative = handle.address() != 0;
        if (!relative) {
            // Some drivers, including older Haiku drivers, only implement top-level windows.
            if (owner != null) {
                flags |= NOT_FOCUSABLE;
            }
            if (!descriptor.decorated()) {
                flags |= BORDERLESS;
            }
            if (descriptor.resizable()) {
                flags |= RESIZABLE;
            }
            try (Arena arena = Arena.ofConfined()) {
                handle = SDL_CreateWindow.require(arena.allocateFrom(descriptor.title()), w, h, flags);
            }
        }
        window = handle;
        input = new SDLInput(window);
        try {
            id = SDL_GetWindowID.number(window);
            if (id == 0) {
                throw SDL_GetWindowID.error();
            }
            if (!relative && owner != null) {
                SDL_SetWindowParent.call(window, owner.window);
                SDL_SetWindowAlwaysOnTop.call(window, flag(true));
                SDL_SetWindowPosition.call(window, x + Math.round(owner.bounds.x()), y + Math.round(owner.bounds.y()));
            } else if (owner == null && descriptor.initialPlacement() instanceof WindowInitialPlacement.Explicit at) {
                SDL_SetWindowPosition.call(window, Math.round(at.logicalOrigin().x()), Math.round(at.logicalOrigin().y()));
            }
            refresh();
            host.windows.put(id, this);
        } catch (RuntimeException | Error failure) {
            SDL_DestroyWindow.call(window);
            throw failure;
        }
    }

    private static int extent(float value) {
        return Math.max(1, Math.round(value));
    }

    private void refresh() {
        try (Arena arena = Arena.ofConfined()) {
            var a = arena.allocate(JAVA_INT);
            var b = arena.allocate(JAVA_INT);
            SDL_GetWindowPosition.check(window, a, b);
            int x = a.get(JAVA_INT, 0);
            int y = b.get(JAVA_INT, 0);
            if (relative) {
                x += Math.round(parent.bounds.x());
                y += Math.round(parent.bounds.y());
            }
            SDL_GetWindowSize.check(window, a, b);
            int w = Math.max(1, a.get(JAVA_INT, 0));
            int h = Math.max(1, b.get(JAVA_INT, 0));
            SDL_GetWindowSizeInPixels.check(window, a, b);
            var pixels = new IntSize(Math.max(1, a.get(JAVA_INT, 0)), Math.max(1, b.get(JAVA_INT, 0)));
            var next = new Rect(x, y, w, h);
            float density = (float) SDL_GetWindowPixelDensity.call(window);
            var size = new SurfaceMetrics(next.size(), pixels, density > 0 ? density : 1, Rect.EMPTY);
            boolean moved = bounds == null || bounds.x() != x || bounds.y() != y;
            boolean resized = !size.equals(metrics);
            bounds = next;
            metrics = size;
            if (resized) {
                generation++;
                if (listener != null) {
                    listener.onMetricsChanged(size);
                }
            } else if (moved && listener != null) {
                listener.onMoved();
            }
        }
    }

    @Override
    public Rect screenBounds() {
        return bounds;
    }

    @Override
    public void setScreenBounds(Rect rect) {
        if (closed) {
            return;
        }
        if (rect.width() != bounds.width() || rect.height() != bounds.height()) {
            SDL_SetWindowSize.call(window, extent(rect.width()), extent(rect.height()));
        }
        if (relative || rect.x() != bounds.x() || rect.y() != bounds.y()) {
            int x = Math.round(rect.x() - (relative ? parent.bounds.x() : 0));
            int y = Math.round(rect.y() - (relative ? parent.bounds.y() : 0));
            SDL_SetWindowPosition.call(window, x, y);
        }
        refresh();
    }

    @Override
    public SurfaceMetrics metrics() {
        return metrics;
    }

    @Override
    public long surfaceID() {
        return Integer.toUnsignedLong(id);
    }

    @Override
    public long surfaceGeneration() {
        return generation;
    }

    @Override
    public SurfaceLifecycleState lifecycleState() {
        if (closed) {
            return SurfaceLifecycleState.CLOSED;
        }
        return visible && !minimized ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED;
    }

    @Override
    public void setEventListener(SurfaceEventListener listener) {
        this.listener = listener;
    }

    @Override
    public void setFramePacing(FramePacingConfig config) {}

    @Override
    public void requestWakeup() {
        host.eventLoop().wakeUp();
    }

    @Override
    public <C> C queryCapability(Class<C> type) {
        if (type.isInstance(input)) {
            return type.cast(input);
        }
        return type.isInstance(this) ? type.cast(this) : null;
    }

    @Override
    public SoftwareFrame acquireFrame(int width, int height) {
        if (!host.eventLoop().isPlatformThread()) {
            throw new IllegalStateException("SDL frames must be acquired on the platform thread");
        }
        return closed || minimized ? null : SDLFrame.acquire(window, width, height, ++frameID);
    }

    @Override
    public void setTitle(String title) {
        try (Arena arena = Arena.ofConfined()) {
            SDL_SetWindowTitle.call(window, arena.allocateFrom(title));
        }
    }

    @Override
    public void setWindowIcon(TrayIconImage image) {
        try (Arena arena = Arena.ofConfined()) {
            var pixels = arena.allocateFrom(JAVA_BYTE, image.rgba8Pixels());
            var icon = SDL_CreateSurfaceFrom.require(image.width(), image.height(), SDLFrame.RGBA32,
                    pixels, image.width() * 4);
            try {
                SDL_SetWindowIcon.call(window, icon);
            } finally {
                SDL_DestroySurface.call(icon);
            }
        }
    }

    @Override
    public void setOwner(long handle) {
        var owner = host.windows.get((int) handle);
        if (owner != this && SDL_SetWindowParent.ok(window, owner == null ? MemorySegment.NULL : owner.window)) {
            parent = owner;
        }
    }

    @Override
    public void setVisible(boolean value) {
        if (closed || visible == value) {
            return;
        }
        (value ? SDL_ShowWindow : SDL_HideWindow).check(window);
        visible = value;
        if (value) {
            if (focusable) {
                SDL_StartTextInput.call(window);
            }
            refresh();
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        SDL_SetWindowFocusable.call(window, flag(enabled && focusable));
    }

    @Override
    public void setFocusable(boolean focusable) {
        this.focusable = focusable;
        SDL_SetWindowFocusable.call(window, flag(enabled && focusable));
    }

    @Override
    public void setAlwaysOnTop(boolean value) {
        SDL_SetWindowAlwaysOnTop.call(window, flag(value));
    }

    @Override
    public void setResizable(boolean value) {
        SDL_SetWindowResizable.call(window, flag(value));
    }

    @Override
    public void setAlpha(float alpha) {
        SDL_SetWindowOpacity.call(window, alpha);
    }

    @Override
    public void setSizeLimits(int minW, int minH, int maxW, int maxH) {
        float scale = metrics.scaleFactor();
        SDL_SetWindowMinimumSize.call(window, Math.round(minW / scale), Math.round(minH / scale));
        SDL_SetWindowMaximumSize.call(window, maxW == Integer.MAX_VALUE ? 0 : Math.round(maxW / scale),
                maxH == Integer.MAX_VALUE ? 0 : Math.round(maxH / scale));
    }

    @Override
    public void setFullscreen(boolean fullscreen) {
        SDL_SetWindowFullscreen.call(window, flag(fullscreen));
    }

    @Override
    public void setMaximized(boolean value) {
        (value ? SDL_MaximizeWindow : SDL_RestoreWindow).call(window);
    }

    @Override
    public void setMinimized(boolean value) {
        (value ? SDL_MinimizeWindow : SDL_RestoreWindow).call(window);
    }

    @Override
    public void toFront() {
        SDL_RaiseWindow.call(window);
    }

    @Override
    public void requestFocus() {
        if (enabled && focusable && visible) {
            toFront();
        }
    }

    @Override
    public void setCursor(CursorShape shape) {
        cursor = shape;
        if (SDL_GetMouseFocus.pointer().equals(window)) {
            host.cursor(cursor);
        }
    }

    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new SDLPopup(this, anchor, size);
    }

    void requestClose() {
        if (listener != null && enabled) {
            listener.onCloseRequested();
        }
    }

    void dispatch(int type, MemorySegment event) {
        switch (type) {
            case 0x204 -> { // EXPOSED
                if (listener != null) {
                    listener.onPaintRequested();
                }
            }
            case 0x205, 0x206, 0x207, 0x213, 0x214, 0x217, 0x218 -> refresh();
            case 0x209, 0x20a, 0x20b -> { // MINIMIZED, MAXIMIZED, RESTORED
                minimized = type == 0x209;
                if (listener != null) {
                    listener.onWindowStateChanged(minimized, type == 0x20a);
                }
            }
            case 0x20e, 0x20f -> { // FOCUS_GAINED, FOCUS_LOST
                if (listener != null && focusable) {
                    listener.onFocusChanged(type == 0x20e);
                }
            }
            case 0x210 -> requestClose();
            default -> {
                if (type == 0x20c) {
                    host.cursor(cursor);
                }
                if (enabled && listener != null) {
                    input.dispatch(type, event, listener);
                }
            }
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        host.windows.remove(id);
        for (var child : List.copyOf(host.windows.values())) {
            if (child.parent == this) {
                child.close();
            }
        }
        SDL_DestroyWindow.call(window);
        if (listener != null) {
            listener.onLifecycleChanged(SurfaceLifecycleState.CLOSED);
            listener = null;
        }
    }
}
