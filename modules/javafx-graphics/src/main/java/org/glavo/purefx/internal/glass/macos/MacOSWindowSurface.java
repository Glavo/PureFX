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

package org.glavo.purefx.internal.glass.macos;

import org.glavo.purefx.internal.glass.spi.nativeview.*;
import org.glavo.purefx.internal.glass.macos.internal.MacOSBackdropMapper;
import org.glavo.purefx.internal.glass.macos.internal.MacOSVersion;
import java.lang.foreign.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.box;
import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;
import org.glavo.purefx.internal.glass.base.geometry.*;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// AppKit top-level window.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSWindowSurface extends MacOSSurface
        implements WindowSurface, WindowBackdropCapability, WindowPlacementCapability, NativeViewHostCapability {
    /// NSWindowStyleMaskTitled.
    private static final long TITLED = 1L;

    /// NSWindowStyleMaskClosable.
    private static final long CLOSABLE = 1L << 1;

    /// NSWindowStyleMaskMiniaturizable.
    private static final long MINIATURIZABLE = 1L << 2;

    /// NSWindowStyleMaskResizable.
    private static final long RESIZABLE = 1L << 3;

    private float minWidth, minHeight;
    private float maxWidth = Integer.MAX_VALUE, maxHeight = Integer.MAX_VALUE;

    /// Outer window frame in desktop points.
    @Override
    public Rect screenBounds() {
        try (var scope = pool(); var a = java.lang.foreign.Arena.ofConfined()) {
            return host.displays.mapper().flip(MacOSDisplays.rect(window, "frame", a));
        }
    }

    /// Positions without activation.
    @Override
    public void setScreenBounds(Rect bounds) {
        // AppKit does not enforce interactive resize limits on setFrame:display:.
        float width = Math.max(minWidth, Math.min(bounds.width(), maxWidth));
        float height = Math.max(minHeight, Math.min(bounds.height(), maxHeight));
        var r = host.displays.mapper().flip(new Rect(bounds.x(), bounds.y(), width, height));
        try (var scope = pool(); var a = java.lang.foreign.Arena.ofConfined()) {
            msg("vRb", window, "setFrame:display:", org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.box(
                    a, r.x(), r.y(), r.width(), r.height()), (byte) 1);
        }
    }

    /// Effective material.
    private WindowBackdrop material = WindowBackdrop.NONE;

    /// AppKit visual effect fallback is available on all supported systems.
    @Override
    public boolean isBackdropSupported(WindowBackdrop value) {
        return value == WindowBackdrop.NONE || MacOSBackdropMapper.isBackdropSupported(value, MacOSVersion.current())
                && cls("NSVisualEffectView").address() != 0;
    }

    /// Current material.
    @Override
    public WindowBackdrop backdrop() {
        return material;
    }

    /// The window retains the wrapper while the surface keeps ownership of its original view.
    @Override
    public boolean setBackdrop(WindowBackdrop value) {
        if (!isBackdropSupported(value))
            return false;
        if (material == value)
            return true;
        try (var scope = pool(); var arena = java.lang.foreign.Arena.ofConfined()) {
            var frame = msg("R", view, "bounds", arena);
            boolean clear = value == WindowBackdrop.NONE;
            if (material != WindowBackdrop.NONE)
                send(view, "removeFromSuperview");
            if (clear)
                send(window, "setContentView:", view);
            else {
                var glass = value == WindowBackdrop.LIQUID_GLASS ? cls("NSGlassEffectView") : NULL;
                var type = glass.address() == 0 ? cls("NSVisualEffectView") : glass;
                var wrapper = (java.lang.foreign.MemorySegment) msg("pR", ptr(cls("NSView"), "alloc"), "initWithFrame:",
                        frame);
                var effect = (java.lang.foreign.MemorySegment) msg("pR", ptr(type, "alloc"), "initWithFrame:", frame);
                if (glass.address() == 0) {
                    msg("vl", effect, "setBlendingMode:", 0L);
                    msg("vl", effect, "setMaterial:", MacOSBackdropMapper.material(value, MacOSVersion.current()));
                }
                msg("vl", effect, "setAutoresizingMask:", 18L);
                msg("vl", view, "setAutoresizingMask:", 18L);
                send(wrapper, "addSubview:", effect);
                send(window, "setContentView:", wrapper);
                send(wrapper, "addSubview:", view);
                send(effect, "release");
                send(wrapper, "release");
            }
            set(window, "setOpaque:", clear);
            set(layer, "setOpaque:", clear);
            send(window, "setBackgroundColor:", ptr(cls("NSColor"), clear ? "windowBackgroundColor" : "clearColor"));
            msg("bp", window, "makeFirstResponder:", view);
            material = value;
            return true;
        }
    }

    /// Creates a hidden window positioned according to the descriptor's initial placement policy.
    MacOSWindowSurface(MacOSPlatformHost host, WindowDescriptor d) {
        super(host, d.initialLogicalSize(), d.decorated()
                ? TITLED | CLOSABLE | MINIATURIZABLE | (d.resizable() ? RESIZABLE : 0L)
                : 0L, false);
        setTitle(d.title());
        applyInitialPlacement(d.initialPlacement());
    }

    /// Positions the window within the chosen screen's visible work area using Cocoa coordinates.
    private void applyInitialPlacement(WindowInitialPlacement placement) {
        if (placement instanceof WindowInitialPlacement.Standard s
                && s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT) {
            return;
        }
        try (var scope = pool(); var arena = Arena.ofConfined()) {
            var screens = ptr(cls("NSScreen"), "screens");
            long count = number(screens, "count");
            var primary = count > 0
                    ? (MemorySegment) msg("pl", screens, "objectAtIndex:", 0L)
                    : ptr(cls("NSScreen"), "mainScreen");
            if (primary.address() == 0) {
                send(window, "center");
                return;
            }
            var winFrame = MacOSDisplays.rect(window, "frame", arena);
            switch (placement) {
                case WindowInitialPlacement.Standard s -> {
                    var target = primary;
                    if (s.kind() == WindowInitialPlacement.Kind.CENTER_CURSOR_DISPLAY && count > 1) {
                        var mouse = (MemorySegment) msg("P", cls("NSEvent"), "mouseLocation", arena);
                        double mx = org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.at(mouse, 0);
                        double my = org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.at(mouse, 1);
                        for (long i = 0; i < count; i++) {
                            var candidate = (MemorySegment) msg("pl", screens, "objectAtIndex:", i);
                            var frame = MacOSDisplays.rect(candidate, "frame", arena);
                            if (mx >= frame.x() && mx < frame.x() + frame.width()
                                    && my >= frame.y() && my < frame.y() + frame.height()) {
                                target = candidate;
                                break;
                            }
                        }
                    }
                    var visible = MacOSDisplays.rect(target, "visibleFrame", arena);
                    float x = visible.x() + Math.max(0f, (visible.width() - winFrame.width()) / 2f);
                    float centeredY = visible.y() + (visible.height() - winFrame.height()) / 2f;
                    float maxY = visible.y() + visible.height() - winFrame.height();
                    // Keep the top titlebar inside visibleFrame even if the window is taller than the screen.
                    float y = Math.min(maxY, Math.max(visible.y(), centeredY));
                    msg("vRb", window, "setFrame:display:",
                            box(arena, x, y, winFrame.width(), winFrame.height()), (byte) 0);
                }
                case WindowInitialPlacement.Explicit explicit -> {
                    var primaryFrame = MacOSDisplays.rect(primary, "frame", arena);
                    float x = explicit.logicalOrigin().x();
                    float y = primaryFrame.height() - explicit.logicalOrigin().y() - winFrame.height();
                    msg("vRb", window, "setFrame:display:",
                            box(arena, x, y, winFrame.width(), winFrame.height()), (byte) 0);
                }
            }
        }
    }

    /// The Dock displays one icon shared by the application.
    @Override
    public void setWindowIcon(TrayIconImage image) {
        MacOSPixels.setIcon(host.loop.app, "setApplicationIconImage:", image);
    }

    /// Changes the native window title.
    @Override
    public void setTitle(String title) {
        try (var scope = pool()) {
            send(window, "setTitle:", str(title));
        }
    }

    private int clientInset(boolean vertical) {
        try (var arena = Arena.ofConfined()) {
            var frame = MacOSDisplays.rect(window, "frame", arena);
            var client = rect(screen(arena, MacOSDisplays.rect(view, "bounds", arena)));
            float distance = vertical ? frame.maxY() - client.maxY() : client.x() - frame.x();
            return Math.round(distance * metrics().scaleFactor());
        }
    }

    @Override
    public int clientX() {
        return clientInset(false);
    }

    @Override
    public int clientY() {
        return clientInset(true);
    }

    @Override
    public void setFocusable(boolean value) {
        focusable = value;
        if (!value && flag(window, "isKeyWindow"))
            send(window, "resignKeyWindow");
    }

    @Override
    public void setEnabled(boolean value) {
        if (enabled == value)
            return;
        enabled = value;
        setClickThrough(false);
        if (!value) {
            input.ime.cancelComposition();
            if (flag(window, "isKeyWindow"))
                send(window, "resignKeyWindow");
        }
    }

    @Override
    public void setOwner(long handle) {
        var old = ptr(window, "parentWindow");
        if (old.address() == handle)
            return;
        if (old.address() != 0)
            send(old, "removeChildWindow:", window);
        if (handle != 0) {
            for (var owner : host.surfaces) {
                if (owner != this && owner.window.address() == handle) {
                    msg("vpl", owner.window, "addChildWindow:ordered:", window, 1L);
                    break;
                }
            }
        }
    }

    @Override
    public void setResizable(boolean value) {
        long current = number(window, "styleMask");
        if (((current & RESIZABLE) != 0) == value)
            return;
        style = value ? style | RESIZABLE : style & ~RESIZABLE;
        msg("vl", window, "setStyleMask:", value ? current | RESIZABLE : current & ~RESIZABLE);
    }

    @Override
    public void setAlpha(float alpha) {
        msg("vd", window, "setAlphaValue:", (double) Math.clamp(alpha, 0f, 1f));
    }

    @Override
    public void toFront() {
        send(window, "orderFront:", NULL);
    }

    @Override
    public void toBack() {
        send(window, "orderBack:", NULL);
    }

    @Override
    public void requestFocus() {
        if (enabled && focusable) {
            send(window, "makeKeyWindow");
            msg("bp", window, "makeFirstResponder:", view);
        }
    }

    @Override
    public void setFullscreen(boolean value) {
        if (responds(window, "toggleFullScreen:") && ((number(window, "styleMask") & (1L << 14)) != 0) != value)
            send(window, "toggleFullScreen:", NULL);
    }

    @Override
    public void setMaximized(boolean value) {
        if (flag(window, "isZoomed") != value)
            send(window, "zoom:", NULL);
    }

    @Override
    public void setMinimized(boolean value) {
        if (flag(window, "isMiniaturized") != value)
            send(window, value ? "miniaturize:" : "deminiaturize:", NULL);
    }

    @Override
    public void setSizeLimits(int minW, int minH, int maxW, int maxH) {
        float scale = metrics().scaleFactor();
        minWidth = Math.max(0, minW) / scale;
        minHeight = Math.max(0, minH) / scale;
        maxWidth = maxW <= 0 ? Integer.MAX_VALUE : maxW / scale;
        maxHeight = maxH <= 0 ? Integer.MAX_VALUE : maxH / scale;
        try (var arena = Arena.ofConfined()) {
            msg("vP", window, "setMinSize:", box(arena, minWidth, minHeight));
            msg("vP", window, "setMaxSize:", box(arena, maxWidth, maxHeight));
        }
    }

    /// Handles client-drawn caption commands without intercepting the widget's pointer events.
    @Override
    public void activateCaptionButton(NonClientHitRegion button) {
        if (lifecycleState() == SurfaceLifecycleState.CLOSED)
            throw new IllegalStateException("Surface closed");
        switch (button) {
            case MINIMIZE_BUTTON -> {
                if ((number(window, "styleMask") & MINIATURIZABLE) != 0)
                    send(window, "miniaturize:", NULL);
            }
            case MAXIMIZE_BUTTON -> {
                if ((number(window, "styleMask") & RESIZABLE) != 0)
                    send(window, "zoom:", NULL);
            }
            case CLOSE_BUTTON -> host.loop.post(listener::onCloseRequested);
            case CLIENT, DRAG_AREA -> {
            }
        }
    }

    /// Shows or hides the window without destroying its contents.
    @Override
    public void setVisible(boolean visible) {
        if (visible) {
            if (enabled && focusable) {
                send(window, "makeKeyAndOrderFront:", NULL);
                set(host.loop.app, "activateIgnoringOtherApps:", true);
            } else
                toFront();
            if (lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
                transition(SurfaceLifecycleState.ACTIVE);
                requestWakeup();
            }
        } else {
            send(window, "orderOut:", NULL);
            if (lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
                transition(SurfaceLifecycleState.OCCLUDED);
            }
        }
    }

    /// Adds a nonactivating child panel.
    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size size) {
        return new MacOSPopupSurface(this, anchor, size);
    }

    /// Detaches children before closing their owner.
    @Override
    public void close() {
        if (lifecycleState() == SurfaceLifecycleState.CLOSED)
            return;
        setOwner(0);
        for (var slot : java.util.List.copyOf(slots))
            slot.close();
        for (var child : List.copyOf(host.surfaces))
            if (child instanceof MacOSPopupSurface panel && panel.owner == this)
                panel.close();
        super.close();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<NativeChildSlot> slots = new java.util.HashSet<>();

    /// Platform container type.
    @Override
    public NativeViewContainerKind containerKind() {
        return NativeViewContainerKind.MACOS_NSVIEW;
    }

    /// Borrowed parent identifier.
    @Override
    public long parentNativeHandle() {
        return view.address();
    }

    /// Creates a hidden child.
    @Override
    public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        var slot = new MacOSNativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class MacOSNativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override
        public NativeSurfaceKind nativeSurfaceKind() {
            return NativeSurfaceKind.MACOS_NSVIEW;
        }

        /// Outer clip and unscaled inner content.
        private final MemorySegment clip, child;

        /// The PureFX content view is flipped, the two children are not.
        MacOSNativeViewSlot(NativeViewSlotConfig config) {
            super(slots::remove);
            try (var a = Arena.ofConfined()) {
                var zero = box(a, 0, 0, 0, 0);
                clip = (MemorySegment) msg("pR", ptr(cls("NSView"), "alloc"), "initWithFrame:", zero);
                child = (MemorySegment) msg("pR", ptr(cls("NSView"), "alloc"), "initWithFrame:", zero);
                set(clip, "setHidden:", true);
                for (var v : List.of(clip, child)) {
                    set(v, "setWantsLayer:", true);
                    set(ptr(v, "layer"), "setMasksToBounds:", true);
                }
                send(clip, "addSubview:", child);
                send(view, "addSubview:", clip);
            }
        }

        /// Borrowed NSView.
        @Override
        public long nativeHandle() {
            return child.address();
        }

        /// Expresses the inner origin in the clip's bottom-left coordinates.
        @Override
        protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            var c = b.intersect(p.physicalClip());
            float s = p.scaleFactor();
            boolean hide = !p.visible() || p.occludedByModal() || c.isEmpty();
            if (!hide)
                try (var a = Arena.ofConfined()) {
                    msg("vR", clip, "setFrame:", box(a, c.x() / s, c.y() / s, c.width() / s, c.height() / s));
                    msg("vR", child, "setFrame:", box(a, (b.x() - c.x()) / s, (c.bottom() - b.bottom()) / s,
                            b.width() / s, b.height() / s));
                }
            set(clip, "setHidden:", hide);
        }

        /// Requests first responder status.
        @Override
        protected void focus() {
            msg("bp", window, "makeFirstResponder:", child);
        }

        /// Releases both owned views.
        @Override
        protected void destroySlot() {
            send(clip, "removeFromSuperview");
            send(child, "release");
            send(clip, "release");
        }
    }
}
