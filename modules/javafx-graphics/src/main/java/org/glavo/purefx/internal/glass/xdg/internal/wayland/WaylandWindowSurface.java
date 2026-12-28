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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.glavo.purefx.internal.glass.spi.nativeview.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandHost.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Desktop shell toplevel.
@SuppressWarnings("restricted")
@NotNullByDefault
final class WaylandWindowSurface extends WaylandSurface
        implements WindowSurface, WindowBackdropCapability, WindowPlacementCapability, NativeViewHostCapability {
    // The compositor owns placement. Keep a virtual origin for Glass screen coordinates.
    private float screenX, screenY;

    @Override
    public Rect screenBounds() {
        var size = metrics().logicalSize();
        return new Rect(screenX, screenY, size.width(), size.height());
    }

    private boolean resizable, decorated, serverDecorated, fullscreen;
    private int minW, minH, maxW, maxH;

    @Override
    int decorationHeight() {
        return decorated && !serverDecorated && !fullscreen && titlebarMode() == TitlebarMode.SYSTEM ? 30 : 0;
    }

    /// Wayland accepts the size but reserves position for the compositor.
    @Override
    public void setScreenBounds(Rect bounds) {
        var size = new Size(Math.max(1, Math.round(bounds.width())), Math.max(1, Math.round(bounds.height())));
        // Custom title bars move a stage by setting its position from a mouse drag.
        if (!fullscreen && !maximized && (bounds.x() != screenX || bounds.y() != screenY)
                && size.equals(metrics().logicalSize())) {
            host.seat.moveWindow(this);
        }
        screenX = bounds.x();
        screenY = bounds.y();
        apply(size, metrics().scaleFactor());
        setResizable(resizable);
    }

    @Override
    public void setOwner(long handle) {
        if (host.surfaces.get(handle) instanceof WaylandWindowSurface parent)
            host.request(role, 1, parent.role);
    }

    @Override
    public void setFullscreen(boolean value) {
        if (value)
            host.request(role, 11, NULL);
        else
            host.request(role, 12);
    }

    @Override
    public void setMaximized(boolean value) {
        host.request(role, value ? 9 : 10);
    }

    @Override
    public void setMinimized(boolean value) {
        if (value)
            host.request(role, 13);
        else
            requestFocus();
    }

    @Override
    public void setSizeLimits(int minW, int minH, int maxW, int maxH) {
        this.minW = Math.max(0, minW);
        this.minH = Math.max(0, minH);
        this.maxW = maxW <= 0 || maxW == Integer.MAX_VALUE ? 0 : Math.max(this.minW, maxW);
        this.maxH = maxH <= 0 || maxH == Integer.MAX_VALUE ? 0 : Math.max(this.minH, maxH);
        setResizable(resizable);
    }

    @Override
    public void setResizable(boolean value) {
        resizable = value;
        Size size = metrics().logicalSize();
        int w = Math.round(size.width()), h = Math.round(size.height()) + decorationHeight();
        host.request(role, 7, value ? maxW : w, value ? (maxH == 0 ? 0 : maxH + decorationHeight()) : h);
        host.request(role, 8, value ? minW : w, value ? minH + decorationHeight() : h);
    }

    @Override
    public void toFront() {
        requestFocus();
    }

    @Override
    public void requestFocus() {
        var manager = host.global("xdg_activation_v1");
        if (manager.address() == 0)
            return;
        var token = host.create(manager, 1, "xdg_activation_token_v1");
        host.listen(token, (op, args) -> {
            if (!isClosed())
                host.request(manager, 2, string(args, 0), surface);
            host.destroy(token, 4);
        });
        if (host.seat.serial != 0)
            host.request(token, 0, host.seat.serial, host.global("wl_seat"));
        host.request(token, 2, surface);
        host.request(token, 3);
    }

    /// Current material.
    private WindowBackdrop material = WindowBackdrop.NONE;

    /// Current accepted material.
    @Override
    public WindowBackdrop backdrop() {
        return material;
    }

    /// Compositor availability.
    @Override
    public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE || host.blurAvailable;
    }

    /// Background-effect proxy owned by the window.
    private MemorySegment effect = NULL;

    /// All materials map to the compositor's blur region.
    @Override
    public boolean setBackdrop(WindowBackdrop value) {
        if (!isBackdropSupported(value))
            return false;
        if (material == value)
            return true;
        if (effect.address() == 0)
            effect = host.create(host.global("ext_background_effect_manager_v1"), 1,
                    "ext_background_effect_surface_v1", surface);
        MemorySegment region = NULL;
        if (value != WindowBackdrop.NONE) {
            region = host.create(host.global("wl_compositor"), 1, "wl_region");
            host.request(region, 1, 0, 0, Integer.MAX_VALUE, Integer.MAX_VALUE);
        }
        host.request(effect, 1, region);
        host.destroy(region, 0);
        commit();
        material = value;
        return true;
    }

    /// Optional decoration negotiation.
    private MemorySegment decoration = NULL;

    /// Latest advertised maximization.
    private boolean maximized;
    private @Nullable Size windowedSize;

    /// Creates a configured toplevel ready for either WSI or shared-memory presentation.
    /// `xdg_toplevel` forbids client-chosen global coordinates, so `descriptor.initialPlacement()` is a no-op.
    WaylandWindowSurface(WaylandHost host, WindowDescriptor descriptor) {
        super(host, descriptor.initialLogicalSize(), 1);
        decorated = descriptor.decorated();
        role = host.create(shell, 1, "xdg_toplevel");
        host.listen(role, (op, args) -> {
            if (op == 1)
                events().onCloseRequested();
            if (op != 0)
                return;
            int w = number(args, 0), h = number(args, 1);
            boolean previous = maximized;
            var states = object(args, 2).reinterpret(24);
            long length = states.get(JAVA_LONG, 0);
            var list = states.get(ADDRESS, 16).reinterpret(length);
            boolean active = false;
            maximized = fullscreen = false;
            for (long offset = 0; offset < length; offset += 4) {
                int state = list.get(JAVA_INT, offset);
                if (state == 1)
                    maximized = true;
                if (state == 2)
                    fullscreen = true;
                if (state == 4)
                    active = true;
            }
            // A zero dimension lets the client choose the size for that axis.
            if ((fullscreen || maximized) && windowedSize == null)
                windowedSize = metrics().logicalSize();
            Size fallback = metrics().logicalSize();
            if (!fullscreen && !maximized && windowedSize != null) {
                fallback = windowedSize;
                windowedSize = null;
            }
            pending = new Size(w > 0 ? w : fallback.width(),
                    h > 0 ? Math.max(1, h - decorationHeight()) : fallback.height());
            if (previous != maximized)
                events().onWindowStateChanged(false, maximized);
            events().onFocusChanged(active);
        });
        setTitle(descriptor.title());
        host.request(role, 3, "org.glavo.purefx");
        var manager = host.global("zxdg_decoration_manager_v1");
        if (manager.address() != 0) {
            decoration = host.create(manager, 1, "zxdg_toplevel_decoration_v1", role);
            host.listen(decoration, (op, args) -> {
                serverDecorated = number(args, 0) == 2;
                setResizable(resizable);
            });
        }
        setResizable(descriptor.resizable());
        if (!descriptor.decorated())
            setTitlebarMode(TitlebarMode.MERGED);
        else
            decorationChanged(TitlebarMode.SYSTEM);
        configure();
    }

    /// Requests client-side or server-side decoration.
    @Override
    protected void decorationChanged(TitlebarMode mode) {
        if (decoration.address() != 0)
            host.request(decoration, 1, mode == TitlebarMode.SYSTEM ? 2 : 1);
    }

    /// Handles client decoration actions using the initiating button serial.
    boolean caption(int serial, float x, float y, int button) {
        var seat = host.global("wl_seat");
        int bar = decorationHeight();
        float width = metrics().logicalSize().width();
        if (resizable && !fullscreen && !maximized && button == 1
                && (bar != 0 || titlebarMode() == TitlebarMode.MERGED)) {
            int edge = (x < 4 ? 4 : x >= width - 4 ? 8 : 0)
                    | (y < 4 ? 1 : y >= metrics().logicalSize().height() + bar - 4 ? 2 : 0);
            if (edge != 0) {
                host.request(role, 6, seat, serial, edge);
                return true;
            }
        }
        NonClientHitRegion part;
        if (bar > 0 && y < bar) {
            part = switch ((int) ((width - x) / bar)) {
                case 0 -> NonClientHitRegion.CLOSE_BUTTON;
                case 1 -> NonClientHitRegion.MAXIMIZE_BUTTON;
                case 2 -> NonClientHitRegion.MINIMIZE_BUTTON;
                default -> NonClientHitRegion.DRAG_AREA;
            };
        } else if (titlebarMode() == TitlebarMode.MERGED)
            part = hit(x, y);
        else
            return false;
        if (button == 2 && part == NonClientHitRegion.DRAG_AREA) {
            host.request(role, 4, seat, serial, Math.round(x), Math.round(y));
            return true;
        }
        if (button != 1)
            return false;
        switch (part) {
            case DRAG_AREA -> host.request(role, 5, seat, serial);
            case MINIMIZE_BUTTON -> host.request(role, 13);
            case MAXIMIZE_BUTTON -> host.request(role, maximized ? 10 : 9);
            case CLOSE_BUTTON -> events().onCloseRequested();
            default -> {
                return false;
            }
        }
        return true;
    }

    /// Sets the UTF-8 window label.
    @Override
    public void setTitle(String title) {
        host.request(role, 2, title);
    }

    private boolean hasIcon;

    @Override
    public void setWindowIcon(TrayIconImage image) {
        var manager = host.global("xdg_toplevel_icon_manager_v1");
        if (manager.address() == 0)
            return;
        int size = Math.max(image.width(), image.height());
        try (var buffer = new WaylandSHMBuffer(host, size, size, () -> {
        })) {
            var icon = host.create(manager, 1, "xdg_toplevel_icon_v1");
            try {
                buffer.addIconBuffer(icon, image);
                host.request(manager, 2, role, icon);
                hasIcon = true;
            } finally {
                // The buffer must outlive the icon, which can be released after set_icon.
                host.destroy(icon, 0);
            }
        }
        if (configured)
            commit();
    }

    @Override
    public void clearWindowIcon() {
        if (!hasIcon)
            return;
        host.request(host.global("xdg_toplevel_icon_manager_v1"), 2, role, NULL);
        hasIcon = false;
        if (configured)
            commit();
    }

    /// A null buffer unmaps the role until a new configure.
    @Override
    public void setVisible(boolean show) {
        if (!show && configured) {
            awaitPresentation();
            configured = false;
            host.request(surface, 1, NULL, 0, 0);
            commit();
        } else if (show && !configured)
            configure();
        visible(show);
    }

    final Deque<WaylandPopupSurface> popups = new ArrayDeque<>();

    /// Anchors a transient to this shell surface.
    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new WaylandPopupSurface(this, anchor, size);
    }

    /// Releases child popups before destroying the parent.
    @Override
    protected void destroy() {
        awaitPresentation();
        for (var slot : java.util.List.copyOf(slots))
            slot.close();
        for (var popup : List.copyOf(popups).reversed())
            popup.close();
        host.destroy(effect, 0);
        host.destroy(decoration, 0);
        super.destroy();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<NativeChildSlot> slots = new java.util.HashSet<>();

    /// Platform container type.
    @Override
    public NativeViewContainerKind containerKind() {
        return NativeViewContainerKind.WAYLAND_SUBSURFACE;
    }

    /// Borrowed parent identifier.
    @Override
    public long parentNativeHandle() {
        return surface.address();
    }

    /// Creates a hidden child.
    @Override
    public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        if (host.global("wl_subcompositor").address() == 0)
            throw new UnsupportedOperationException("No Wayland subcompositor");
        var slot = new WaylandNativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class WaylandNativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override
        public NativeSurfaceKind nativeSurfaceKind() {
            return NativeSurfaceKind.WAYLAND_SURFACE;
        }

        /// Owned wl_surface and its subsurface role.
        private final MemorySegment child, role;

        /// Creates an independent surface for the external producer.
        WaylandNativeViewSlot(NativeViewSlotConfig config) {
            super(slots::remove);
            child = host.create(host.global("wl_compositor"), 0, "wl_surface");
            role = host.create(host.global("wl_subcompositor"), 1, "wl_subsurface", child, surface);
            host.request(role, 5);
        }

        /// Borrowed wl_surface.
        @Override
        public long nativeHandle() {
            return child.address();
        }

        /// Shared Wayland display.
        @Override
        public long nativeDisplayHandle() {
            return WaylandWindowSurface.this.nativeDisplayHandle();
        }

        /// Hides clipped content by detaching its buffer.
        @Override
        protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            if (!p.visible() || p.occludedByModal() || !b.intersects(p.physicalClip())) {
                host.request(child, 1, NULL, 0, 0);
                host.request(child, 6);
            } else
                host.request(role, 1, Math.round(b.x() / p.scaleFactor()), Math.round(b.y() / p.scaleFactor()));
            commit();
        }

        /// The compositor assigns focus from seat events.
        @Override
        protected void focus() {}

        /// Retires the role before its surface.
        @Override
        protected void destroySlot() {
            host.destroy(role, 0);
            host.destroy(child, 0);
        }
    }
}
