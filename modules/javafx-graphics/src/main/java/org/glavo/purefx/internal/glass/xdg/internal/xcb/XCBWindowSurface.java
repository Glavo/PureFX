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

package org.glavo.purefx.internal.glass.xdg.internal.xcb;

import org.glavo.purefx.internal.glass.spi.nativeview.*;
import java.lang.foreign.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.host.WindowInitialPlacement;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;
import org.jetbrains.annotations.NotNullByDefault;
import static java.nio.charset.StandardCharsets.UTF_8;

/// ICCCM top level.
@NotNullByDefault
final class XCBWindowSurface extends XCBSurface
        implements WindowSurface, WindowBackdropCapability, WindowPlacementCapability, NativeViewHostCapability {
    /// Resolves the client origin after WM reparenting.
    @Override
    public Rect screenBounds() {
        int xy = api.translate(id, api.root, 0, 0);
        float scale = metrics().scaleFactor();
        var size = metrics().logicalSize();
        return new Rect((xy >> 16) / scale, (short) xy / scale, size.width(), size.height());
    }

    private boolean mappedOnce;
    private int positionHint;
    private boolean resizable;
    private int minW, minH, maxW, maxH;

    private boolean focusable = true;

    @Override
    public void setFocusable(boolean value) {
        focusable = value;
        updateInputHint();
    }

    @Override
    public void setEnabled(boolean value) {
        super.setEnabled(value);
        updateInputHint();
    }

    private void updateInputHint() {
        // A window blocked by a modal dialog cannot accept input on reactivation.
        api.words(id, "WM_HINTS", 35, 1, focusable && isEnabled() ? 1 : 0, 0, 0, 0, 0, 0, 0, 0);
    }

    @Override
    public void setOwner(long handle) {
        if (handle != 0)
            api.words(id, "WM_TRANSIENT_FOR", 33, (int) handle);
    }

    @Override
    public void setAlpha(float opacity) {
        api.words(id, "_NET_WM_WINDOW_OPACITY", 6, (int) Math.round(0xffffffffL * (double) opacity));
    }

    @Override
    public void setFullscreen(boolean value) {
        api.message(api.root, id, "_NET_WM_STATE", value ? 1 : 0, api.atom("_NET_WM_STATE_FULLSCREEN"), 0, 1);
    }

    @Override
    public void setMaximized(boolean value) {
        api.message(api.root, id, "_NET_WM_STATE", value ? 1 : 0,
                api.atom("_NET_WM_STATE_MAXIMIZED_VERT"), api.atom("_NET_WM_STATE_MAXIMIZED_HORZ"), 1);
    }

    @Override
    public void setMinimized(boolean value) {
        if (value)
            api.message(api.root, id, "WM_CHANGE_STATE", 3);
        else
            setVisible(true);
    }

    @Override
    public void requestFocus() {
        api.message(api.root, id, "_NET_ACTIVE_WINDOW", 1, 0, 0);
    }

    @Override
    public void toFront() {
        stack(0);
    }

    @Override
    public void toBack() {
        stack(1);
    }

    private void stack(int mode) {
        try (var a = Arena.ofConfined()) {
            api.request("configure_window", id, 64, a.allocateFrom(ValueLayout.JAVA_INT, mode));
        }
    }

    @Override
    public void setSizeLimits(int minW, int minH, int maxW, int maxH) {
        this.minW = minW;
        this.minH = minH;
        this.maxW = maxW;
        this.maxH = maxH;
        setResizable(resizable);
    }

    @Override
    public void setResizable(boolean value) {
        resizable = value;
        var size = metrics().physicalSize();
        constrain(size.width(), size.height());
    }

    private void constrain(int w, int h) {
        int maxWidth = maxW <= 0 ? Integer.MAX_VALUE : maxW;
        int maxHeight = maxH <= 0 ? Integer.MAX_VALUE : maxH;
        api.words(id, "WM_NORMAL_HINTS", 41, 48 | positionHint, 0, 0, w, h,
                resizable ? minW : w, resizable ? minH : h,
                resizable ? maxWidth : w, resizable ? maxHeight : h,
                0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    @Override
    public void setScreenBounds(Rect bounds) {
        float s = metrics().scaleFactor();
        if (!mappedOnce)
            positionHint = 1; // USPosition
        if (!mappedOnce || !resizable) {
            constrain(Math.max(1, Math.round(bounds.width() * s)), Math.max(1, Math.round(bounds.height() * s)));
        }
        try (var a = java.lang.foreign.Arena.ofConfined()) {
            api.request("configure_window", id, 15, a.allocateFrom(java.lang.foreign.ValueLayout.JAVA_INT,
                    Math.round(bounds.x() * s), Math.round(bounds.y() * s), Math.max(1, Math.round(bounds.width() * s)),
                    Math.max(1, Math.round(bounds.height() * s))));
            api.request("flush");
        }
        updateMetrics(new Size(Math.max(1, Math.round(bounds.width() * s)) / s,
                Math.max(1, Math.round(bounds.height() * s)) / s), s);
    }

    /// Current accepted material.
    @Override
    public WindowBackdrop backdrop() {
        return WindowBackdrop.NONE;
    }

    /// Compositor availability.
    @Override
    public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE;
    }

    /// No portable X11 blur protocol.
    @Override
    public boolean setBackdrop(WindowBackdrop value) {
        return isBackdropSupported(value);
    }

    /// Sets properties and applies initial placement hints before the first map.
    XCBWindowSurface(XCBHost host, WindowDescriptor descriptor) {
        // Apply pre-map sizes synchronously, before the WM can redirect ConfigureWindow.
        super(host, descriptor.initialLogicalSize(), descriptor.transparent());
        api.words(id, "WM_PROTOCOLS", 4, api.atom("WM_DELETE_WINDOW"));
        if (!descriptor.decorated())
            setTitlebarMode(TitlebarMode.MERGED);
        resizable = descriptor.resizable();
        applyInitialPlacement(descriptor);
        setTitle(descriptor.title());
    }

    /// Configures initial position and `WM_NORMAL_HINTS` while preserving non-resizable size hints.
    private void applyInitialPlacement(WindowDescriptor descriptor) {
        var size = metrics().physicalSize();
        int flags = descriptor.resizable() ? 0 : 48; // PMinSize | PMaxSize
        int x = 0;
        int y = 0;
        boolean place = false;
        switch (descriptor.initialPlacement()) {
            case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT -> {
            }
            case WindowInitialPlacement.Standard _ -> {
                var displays = host.topology().displays();
                if (!displays.isEmpty()) {
                    var target = displays.stream().filter(org.glavo.purefx.internal.glass.spi.host.DisplayInfo::primary)
                            .findFirst().orElse(displays.getFirst());
                    var work = target.logicalWorkArea();
                    float s = host.scale;
                    int workLeft = Math.round(work.x() * s);
                    int workTop = Math.round(work.y() * s);
                    int workW = Math.round(work.width() * s);
                    int workH = Math.round(work.height() * s);
                    x = workLeft + Math.max(0, (workW - size.width()) / 2);
                    y = workTop + Math.max(0, (workH - size.height()) / 2);
                    flags |= 1 << 2; // PPosition
                    place = true;
                }
            }
            case WindowInitialPlacement.Explicit explicit -> {
                x = Math.round(explicit.logicalOrigin().x() * host.scale);
                y = Math.round(explicit.logicalOrigin().y() * host.scale);
                flags |= 1; // USPosition
                place = true;
            }
        }
        if (place) {
            positionHint = flags & 5;
            try (var a = Arena.ofConfined()) {
                api.request("configure_window", id, 0x03, a.allocateFrom(ValueLayout.JAVA_INT, x, y));
            }
        }
        if (flags != 0) {
            int minW = descriptor.resizable() ? 0 : size.width();
            int minH = descriptor.resizable() ? 0 : size.height();
            api.words(id, "WM_NORMAL_HINTS", 41, flags, x, y, size.width(), size.height(),
                    minW, minH, minW, minH, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }
    }

    /// Publishes one EWMH icon in top-down, unpremultiplied ARGB order.
    @Override
    public void setWindowIcon(TrayIconImage image) {
        var rgba = image.rgba8Pixels();
        var words = new int[2 + rgba.length / 4];
        words[0] = image.width();
        words[1] = image.height();
        for (int i = 0; i < rgba.length; i += 4) {
            words[2 + i / 4] = (rgba[i + 3] << 24) | ((rgba[i] & 255) << 16)
                    | ((rgba[i + 1] & 255) << 8) | (rgba[i + 2] & 255);
        }
        api.words(id, "_NET_WM_ICON", 6, words);
        api.request("flush");
    }

    /// Publishes the UTF-8 title.
    @Override
    public void setTitle(String title) {
        api.bytes(id, api.atom("_NET_WM_NAME"), api.atom("UTF8_STRING"), title.getBytes(UTF_8));
        api.bytes(id, api.atom("WM_NAME"), 31, title.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        api.request("flush");
    }

    /// Requests mapping or unmapping.
    @Override
    public void setVisible(boolean visible) {
        if (visible && !mappedOnce) {
            try (var a = Arena.ofConfined()) {
                api.request("change_window_attributes", id, 1 << 9, a.allocateFrom(ValueLayout.JAVA_INT, 0));
            }
            mappedOnce = true;
        }
        visible(visible);
        api.request(visible ? "map_window" : "unmap_window", id);
        api.request("flush");
    }

    /// Creates an override-redirect child overlay.
    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new XCBPopupSurface(this, anchor, size);
    }

    /// Retires dependent popups first.
    @Override
    protected void destroy() {
        for (var slot : java.util.List.copyOf(slots))
            slot.close();
        for (var w : java.util.List.copyOf(host.windows.values())) {
            if (w instanceof XCBPopupSurface popup && popup.owner == this)
                popup.close();
        }
        super.destroy();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<NativeChildSlot> slots = new java.util.HashSet<>();

    /// Platform container type.
    @Override
    public NativeViewContainerKind containerKind() {
        return NativeViewContainerKind.X11_WINDOW;
    }

    /// Borrowed parent identifier.
    @Override
    public long parentNativeHandle() {
        return Integer.toUnsignedLong(id);
    }

    /// Creates a hidden child.
    @Override
    public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        var slot = new XCBNativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class XCBNativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override
        public NativeSurfaceKind nativeSurfaceKind() {
            return NativeSurfaceKind.XCB_WINDOW;
        }

        /// Clipping parent and child XIDs.
        private final int clip = api.id(), child = api.id();

        /// Inherits the parent visual and depth.
        XCBNativeViewSlot(NativeViewSlotConfig config) {
            super(slots::remove);
            api.request("create_window", 0, clip, id, 0, 0, 1, 1, 0, 1, 0, 0, MemorySegment.NULL);
            api.request("create_window", 0, child, clip, 0, 0, 1, 1, 0, 1, 0, 0, MemorySegment.NULL);
            api.request("flush");
        }

        /// Unsigned XID.
        @Override
        public long nativeHandle() {
            return Integer.toUnsignedLong(child);
        }

        /// Borrowed XCB connection.
        @Override
        public long nativeDisplayHandle() {
            return api.connection.address();
        }

        /// Preserves the viewport during partial clipping.
        @Override
        protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            var c = b.intersect(p.physicalClip());
            if (!p.visible() || p.occludedByModal() || c.isEmpty())
                api.request("unmap_window", clip);
            else
                try (var a = Arena.ofConfined()) {
                    api.request("configure_window", clip, 15, a.allocateFrom(ValueLayout.JAVA_INT,
                            c.x(), c.y(), c.width(), c.height()));
                    api.request("configure_window", child, 15, a.allocateFrom(ValueLayout.JAVA_INT,
                            b.x() - c.x(), b.y() - c.y(), b.width(), b.height()));
                    api.request("map_window", child);
                    api.request("map_window", clip);
                }
            api.request("flush");
        }

        /// Requests keyboard focus.
        @Override
        protected void focus() {
            api.request("set_input_focus", 2, child, 0);
            api.request("flush");
        }

        /// X11 recursively destroys descendants.
        @Override
        protected void destroySlot() {
            api.request("destroy_window", clip);
            api.request("flush");
        }
    }
}
