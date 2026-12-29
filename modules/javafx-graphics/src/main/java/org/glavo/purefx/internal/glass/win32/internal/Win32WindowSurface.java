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

package org.glavo.purefx.internal.glass.win32.internal;

import org.jetbrains.annotations.Nullable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.FutureTask;
import org.glavo.purefx.internal.glass.spi.nativeview.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.host.WindowInitialPlacement;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Top-level client surface with explicitly owned popup lifetimes.
@NotNullByDefault
final class Win32WindowSurface extends Win32Surface implements WindowSurface, WindowPlacementCapability,
        NativeViewHostCapability, PresentationSurfaceResetCapability {
    /// Outer frame relative to the owning monitor.
    @Override
    public Rect screenBounds() {
        requireLive();
        try (var a = Arena.ofConfined()) {
            var r = a.allocate(16, 4);
            GetWindowRect.check(hwnd, r);
            long id = MonitorFromWindow.pointer(hwnd, 2).address();
            for (int attempt = 0; attempt < 2; attempt++) {
                for (var d : loop.displays.displays())
                    if (d.displayID() == id)
                        return d.logical(Win32Displays.rect(r, 0));
                if (attempt == 0)
                    loop.displays.refresh();
            }
            throw new IllegalStateException("Monitor disconnected");
        }
    }

    /// Moves without changing activation or stacking order.
    @Override
    public void setScreenBounds(Rect bounds) {
        requireLive();
        var r = loop.displays.target(bounds).physical(bounds);
        placeWindow(r);
    }

    /// Owned windows are closed before the parent HWND.
    final HashSet<Win32PopupSurface> popups = new HashSet<>();
    private final boolean decorated;

    /// Creates an initially hidden client area.
    Win32WindowSurface(Win32EventLoop loop, WindowDescriptor descriptor) {
        super(loop, create(loop, descriptor));
        decorated = descriptor.decorated();
    }

    /// Converts the requested logical client size into the decorated outer size and applies initial placement.
    private static MemorySegment create(Win32EventLoop loop, WindowDescriptor descriptor) {
        int style = descriptor.decorated() ? 0x00CA0000 : 0x80000000;
        if (descriptor.decorated() && descriptor.resizable())
            style |= WS_THICKFRAME | WS_MAXIMIZEBOX;
        style |= 0x02000000; // WS_CLIPCHILDREN keeps parent painting from overdrawing native child slots.
        try (var temp = Arena.ofConfined()) {
            var placement = descriptor.initialPlacement();
            int systemDPI = Win32DPI.system();
            MemorySegment monitor = NULL;
            int dpi = systemDPI;
            switch (placement) {
                case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT -> {
                }
                case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.CENTER_PRIMARY -> {
                    monitor = MonitorFromPoint.exactPointer(temp.allocate(Win32ABI.POINT_LAYOUT), 1);
                    dpi = Win32DPI.monitor(monitor, temp, systemDPI);
                }
                case WindowInitialPlacement.Standard _ -> {
                    var cursor = temp.allocate(Win32ABI.POINT_LAYOUT);
                    if (GetCursorPos.exactInt(cursor) == 0)
                        cursor.fill((byte) 0);
                    monitor = MonitorFromPoint.exactPointer(cursor, 1);
                    dpi = Win32DPI.monitor(monitor, temp, systemDPI);
                }
                case WindowInitialPlacement.Explicit explicit -> {
                    float sysScale = systemDPI / 96f;
                    int estX = Math.round(explicit.logicalOrigin().x() * sysScale);
                    int estY = Math.round(explicit.logicalOrigin().y() * sysScale);
                    monitor = MonitorFromPoint.exactPointer(temp.allocateFrom(JAVA_INT, estX, estY), 1);
                    dpi = Win32DPI.monitor(monitor, temp, systemDPI);
                }
            }
            float scale = dpi / 96f;
            var rect = temp.allocate(16, 4);
            rect.set(JAVA_INT, 8, Math.round(descriptor.initialLogicalSize().width() * scale));
            rect.set(JAVA_INT, 12, Math.round(descriptor.initialLogicalSize().height() * scale));
            Win32DPI.adjust(rect, style, dpi);
            int outerW = rect.get(JAVA_INT, 8) - rect.get(JAVA_INT, 0);
            int outerH = rect.get(JAVA_INT, 12) - rect.get(JAVA_INT, 4);

            int x;
            int y;
            switch (placement) {
                case WindowInitialPlacement.Standard s when s.kind() == WindowInitialPlacement.Kind.SYSTEM_DEFAULT -> {
                    x = y = descriptor.decorated() ? Integer.MIN_VALUE : 0;
                }
                case WindowInitialPlacement.Standard _ -> {
                    if (monitor.address() != 0) {
                        var info = temp.allocate(40, 4);
                        info.set(JAVA_INT, 0, 40);
                        GetMonitorInfoW.check(monitor, info);
                        int workLeft = info.get(JAVA_INT, 20);
                        int workTop = info.get(JAVA_INT, 24);
                        int workRight = info.get(JAVA_INT, 28);
                        int workBottom = info.get(JAVA_INT, 32);
                        x = workLeft + Math.max(0, (workRight - workLeft - outerW) / 2);
                        y = workTop + Math.max(0, (workBottom - workTop - outerH) / 2);
                    } else {
                        x = y = descriptor.decorated() ? Integer.MIN_VALUE : 0;
                    }
                }
                case WindowInitialPlacement.Explicit explicit -> {
                    x = Math.round(explicit.logicalOrigin().x() * scale);
                    y = Math.round(explicit.logicalOrigin().y() * scale);
                }
            }
            return loop.createHandle(0, style, descriptor.title(), x, y, outerW, outerH, NULL);
        }
    }

    @SuppressWarnings("restricted")
    static MemorySegment createIcon(TrayIconImage image, boolean icon, int x, int y) {
        try (var a = Arena.ofConfined()) {
            int w = image.width(), h = image.height();
            var info = a.allocate(40, 4);
            info.set(JAVA_INT, 0, 40);
            info.set(JAVA_INT, 4, w);
            info.set(JAVA_INT, 8, -h);
            info.set(JAVA_SHORT, 12, (short) 1);
            info.set(JAVA_SHORT, 14, (short) 32);
            var out = a.allocate(ADDRESS);
            var bitmap = CreateDIBSection.handle(NULL, info, 0, out, NULL, 0);
            MemorySegment mask = NULL;
            try {
                var rgba = image.rgba8Pixels();
                var bits = out.get(ADDRESS, 0).reinterpret(rgba.length);
                for (int i = 0; i < rgba.length; i += 4) {
                    int alpha = rgba[i + 3] & 255;
                    for (int j = 0; j < 3; j++)
                        bits.set(JAVA_BYTE, i + j, (byte) (((rgba[i + 2 - j] & 255) * alpha + 127) / 255));
                    bits.set(JAVA_BYTE, i + 3, (byte) alpha);
                }
                mask = CreateBitmap.handle(w, h, 1, 1, a.allocate(((w + 15L) / 16) * 2 * h));
                var layout = Win32ABI.CURRENT.icon;
                var spec = a.allocate(layout);
                spec.set(JAVA_INT, 0, icon ? 1 : 0);
                spec.set(JAVA_INT, Win32ABI.offset(layout, "xHotspot"), x);
                spec.set(JAVA_INT, Win32ABI.offset(layout, "yHotspot"), y);
                spec.set(ADDRESS, Win32ABI.offset(layout, "hbmMask"), mask);
                spec.set(ADDRESS, Win32ABI.offset(layout, "hbmColor"), bitmap);
                return CreateIconIndirect.handle(spec);
            } finally {
                if (mask.address() != 0)
                    DeleteObject.number(mask);
                DeleteObject.number(bitmap);
            }
        }
    }

    /// Private HICON shared by the taskbar and caption while the HWND is alive.
    private MemorySegment icon = NULL;

    /// Updates both WM_SETICON slots before releasing the previously installed icon.
    @Override
    public void setWindowIcon(TrayIconImage image) {
        requireLive();
        installIcon(createIcon(image, true, 0, 0));
    }

    /// Never destroys borrowed class icons returned by the window procedure.
    private void installIcon(MemorySegment next) {
        SendMessageW.result(hwnd, 0x80, 1L, next.address());
        SendMessageW.result(hwnd, 0x80, 0L, next.address());
        var previous = icon;
        icon = next;
        if (previous.address() != 0)
            DestroyIcon.number(previous);
    }

    private static final int WS_THICKFRAME = 0x40000;
    private static final int WS_MAXIMIZEBOX = 0x10000;
    private static final int GWL_STYLE = -16;
    private int minWidth, minHeight, maxWidth, maxHeight;
    private @Nullable IntRect restoredBounds;
    private int restoredStyle;
    private boolean focusable = true;
    private @Nullable Win32WindowSurface owner;
    private final HashSet<Win32WindowSurface> owned = new HashSet<>();

    @Override
    public void setFocusable(boolean value) {
        requireLive();
        focusable = value;
        int style = GetWindowLongW.number(hwnd, GWL_EXSTYLE);
        SetWindowLongW.number(hwnd, GWL_EXSTYLE, value ? style & ~WS_EX_NOACTIVATE : style | WS_EX_NOACTIVATE);
    }

    @Override
    public int clientX() {
        return clientOffset(0);
    }

    @Override
    public int clientY() {
        return clientOffset(4);
    }

    private int clientOffset(int axis) {
        requireLive();
        try (var temp = Arena.ofConfined()) {
            var point = temp.allocate(8, 4);
            var frame = temp.allocate(16, 4);
            ClientToScreen.exactCheck(hwnd, point);
            GetWindowRect.check(hwnd, frame);
            return point.get(JAVA_INT, axis) - frame.get(JAVA_INT, axis);
        }
    }

    @Override
    public void setOwner(long handle) {
        requireLive();
        var next = loop.owner(handle);
        for (var parent = next; parent != null; parent = parent.owner) {
            if (parent == this)
                throw new IllegalArgumentException("Cyclic window ownership");
        }
        if (owner != null)
            owner.owned.remove(this);
        owner = next;
        if (owner != null)
            owner.owned.add(this);
        if (Win32ABI.CURRENT.ptrSize == 8)
            SetWindowLongPtrW.result(hwnd, -8, handle);
        else
            SetWindowLongW.number(hwnd, -8, (int) handle);
    }

    @Override
    public void setEnabled(boolean enabled) {
        requireLive();
        EnableWindow.number(hwnd, enabled ? 1 : 0);
    }

    @Override
    public void setAlwaysOnTop(boolean top) {
        requireLive();
        SetWindowPos.check(hwnd, MemorySegment.ofAddress(top ? -1 : -2), 0, 0, 0, 0, 0x13);
    }

    @Override
    public void setResizable(boolean value) {
        requireLive();
        // An undecorated stage must keep its entire frame available to the scene.
        if (!decorated)
            return;
        int old = restoredBounds == null ? GetWindowLongW.number(hwnd, GWL_STYLE) : restoredStyle;
        int bits = WS_THICKFRAME | WS_MAXIMIZEBOX;
        int style = value ? old | bits : old & ~bits;
        if (restoredBounds != null)
            restoredStyle = style;
        else if (style != old) {
            SetWindowLongW.number(hwnd, GWL_STYLE, style);
            SetWindowPos.check(hwnd, NULL, 0, 0, 0, 0, 0x37);
        }
    }

    @Override
    public void setAlpha(float alpha) {
        requireLive();
        int style = GetWindowLongW.number(hwnd, GWL_EXSTYLE);
        if (alpha >= 1) {
            if ((style & WS_EX_LAYERED) != 0)
                SetWindowLongW.number(hwnd, GWL_EXSTYLE, style & ~WS_EX_LAYERED);
        } else {
            SetWindowLongW.number(hwnd, GWL_EXSTYLE, style | WS_EX_LAYERED);
            SetLayeredWindowAttributes.check(hwnd, 0, (byte) Math.round(alpha * 255), 2);
        }
    }

    @Override
    public void toFront() {
        requireLive();
        SetWindowPos.check(hwnd, NULL, 0, 0, 0, 0, 0x13);
    }

    @Override
    public void toBack() {
        requireLive();
        SetWindowPos.check(hwnd, MemorySegment.ofAddress(1), 0, 0, 0, 0, 0x13);
    }

    @Override
    public void requestFocus() {
        requireLive();
        if (!focusable)
            return;
        SetForegroundWindow.number(hwnd);
        SetFocus.pointer(hwnd);
    }

    @Override
    public void setMinimized(boolean value) {
        requireLive();
        ShowWindow.number(hwnd, value ? 6 : 9);
    }

    @Override
    public void setMaximized(boolean value) {
        requireLive();
        ShowWindow.number(hwnd, value ? 3 : 9);
    }

    @Override
    public void setSizeLimits(int minW, int minH, int maxW, int maxH) {
        requireLive();
        minWidth = minW;
        minHeight = minH;
        maxWidth = maxW;
        maxHeight = maxH;
    }

    @SuppressWarnings("restricted")
    void applySizeLimits(long pointer) {
        if (pointer == 0 || restoredBounds != null)
            return;
        var limits = MemorySegment.ofAddress(pointer).reinterpret(40);
        if (minWidth > 0)
            limits.set(JAVA_INT, 24, Math.max(minWidth, limits.get(JAVA_INT, 24)));
        if (minHeight > 0)
            limits.set(JAVA_INT, 28, Math.max(minHeight, limits.get(JAVA_INT, 28)));
        if (maxWidth > 0 && maxWidth < Integer.MAX_VALUE)
            limits.set(JAVA_INT, 32, maxWidth);
        if (maxHeight > 0 && maxHeight < Integer.MAX_VALUE)
            limits.set(JAVA_INT, 36, maxHeight);
    }

    @Override
    public void setFullscreen(boolean value) {
        requireLive();
        if (value == (restoredBounds != null))
            return;
        IntRect bounds;
        int style;
        if (value) {
            try (var temp = Arena.ofConfined()) {
                var monitor = temp.allocate(40, 4);
                monitor.set(JAVA_INT, 0, 40);
                GetMonitorInfoW.check(MonitorFromWindow.handle(hwnd, 2), monitor);
                bounds = Win32Displays.rect(monitor, 4);
                var previous = temp.allocate(16, 4);
                GetWindowRect.check(hwnd, previous);
                restoredBounds = Win32Displays.rect(previous, 0);
                restoredStyle = GetWindowLongW.number(hwnd, GWL_STYLE);
                style = restoredStyle & ~0x00cf0000 | 0x80000000;
            }
        } else {
            bounds = restoredBounds;
            style = restoredStyle;
            restoredBounds = null;
        }
        SetWindowLongW.number(hwnd, GWL_STYLE, style);
        SetWindowPos.check(hwnd, NULL, bounds.x(), bounds.y(), bounds.width(), bounds.height(), 0x34);
    }

    /// Sets the native caption.
    @Override
    public void setTitle(String title) {
        requireLive();
        try (var temp = Arena.ofConfined()) {
            SetWindowTextW.check(hwnd, temp.allocateFrom(title, StandardCharsets.UTF_16LE));
        }
    }

    /// Showing the owner also reveals pending popups without activating them.
    @Override
    public void setVisible(boolean visible) {
        requireLive();
        ShowWindow.number(hwnd, !visible ? 0 : focusable ? 5 : 4);
        if (lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
            transition(visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED);
        }
        if (visible)
            notifySlots();
        for (var popup : popups.toArray(Win32PopupSurface[]::new)) {
            ShowWindow.number(popup.hwnd, visible ? 4 : 0);
            if (popup.lifecycleState() != SurfaceLifecycleState.HIBERNATED) {
                popup.transition(visible ? SurfaceLifecycleState.ACTIVE : SurfaceLifecycleState.OCCLUDED);
            }
        }
    }

    /// Closes owned popups whenever the top-level window moves so screen-space anchors never drift.
    @Override
    void onMoved() {
        for (var popup : popups.toArray(Win32PopupSurface[]::new))
            popup.close();
        notifySlots();
    }

    /// Opens a tool window at the requested logical anchor.
    @Override
    public PopupSurface createPopup(PopupAnchor anchor, Size logicalSize) {
        requireLive();
        return new Win32PopupSurface(this, anchor, logicalSize);
    }

    /// Closes owned HWNDs while their owner is still valid.
    @Override
    void detachOwned() {
        // user32 destroys owned HWNDs implicitly. Revoke COM targets while their handles are still valid.
        if (owner != null)
            owner.owned.remove(this);
        owner = null;
        for (var child : owned.toArray(Win32WindowSurface[]::new))
            child.close();
        if (icon.address() != 0)
            installIcon(NULL);
        destroyChild();
        for (var slot : java.util.List.copyOf(slots))
            slot.close();
        for (var popup : popups.toArray(Win32PopupSurface[]::new))
            popup.close();
    }

    /// Children owned by this top-level window.
    private final java.util.Set<Win32NativeViewSlot> slots = new java.util.HashSet<>();

    /// Ensures the top-level window clips child HWNDs when painting.
    private void ensureClipChildren() {
        int style = GetWindowLongW.number(hwnd, -16);
        if ((style & 0x02000000) == 0)
            SetWindowLongW.number(hwnd, -16, style | 0x02000000);
    }

    /// Keeps the swapchain presentation child behind all native view slots.
    private void keepRenderChildBehind() {
        var target = renderHWND;
        if (target != null)
            SetWindowPos.check(target, MemorySegment.ofAddress(1), 0, 0, 0, 0, 0x13);
    }

    /// Notifies live native view slots that host window position or visibility changed.
    void notifySlots() {
        for (var slot : java.util.List.copyOf(slots))
            slot.notifyParentChanged();
    }

    /// Platform container type.
    @Override
    public NativeViewContainerKind containerKind() {
        return NativeViewContainerKind.WIN32_HWND;
    }

    /// Borrowed parent identifier.
    @Override
    public long parentNativeHandle() {
        return hwnd.address();
    }

    /// Creates a hidden child.
    @Override
    public NativeViewHandle createNativeViewSlot(NativeViewSlotConfig config) {
        loop.checkOwner();
        var slot = new Win32NativeViewSlot(config);
        slots.add(slot);
        return slot;
    }

    /// Native child and its clipping state.
    @NotNullByDefault
    private final class Win32NativeViewSlot extends NativeChildSlot {
        /// Handle family.
        @Override
        public NativeSurfaceKind nativeSurfaceKind() {
            return NativeSurfaceKind.WIN32_HWND;
        }

        /// Child window.
        private final MemorySegment child;

        /// Creates the initially hidden child above any presentation surface.
        Win32NativeViewSlot(NativeViewSlotConfig config) {
            super(slot -> slots.remove((Win32NativeViewSlot) slot));
            ensureClipChildren();
            child = loop.createNativeSlot(config, hwnd);
            // CreateWindowExW appends WS_CHILD windows at the bottom, which would hide slots behind renderHWND.
            SetWindowPos.check(child, NULL, 0, 0, 0, 0, 0x13);
            keepRenderChildBehind();
        }

        /// Replays committed placement when host position or visibility changes.
        void notifyParentChanged() {
            replayPlacement();
        }

        /// Borrowed HWND.
        @Override
        public long nativeHandle() {
            return child.address();
        }

        /// Applies a client-relative region before exposing the child.
        @Override
        protected void place(NativeViewPlacement p) {
            var b = p.physicalBounds();
            var c = b.intersect(p.physicalClip());
            if (!p.visible() || p.occludedByModal() || c.isEmpty()) {
                ShowWindow.number(child, 0);
                return;
            }
            SetWindowPos.check(child, NULL, b.x(), b.y(), b.width(), b.height(), 0x14);
            var region = c.equals(b) ? NULL
                    : CreateRectRgn.pointer(c.x() - b.x(), c.y() - b.y(),
                            c.right() - b.x(), c.bottom() - b.y());
            if ((!c.equals(b) && region.address() == 0) || SetWindowRgn.number(child, region, 1) == 0) {
                if (region.address() != 0)
                    DeleteObject.number(region);
                ShowWindow.number(child, 0);
                throw new IllegalStateException("Cannot clip native view");
            }
            ShowWindow.number(child, 8);
        }

        /// Adds the same modifier snapshot used for ordinary host keyboard events.
        @Override
        public boolean preempt(HostKeyEvent event) {
            return super.preempt(
                    new HostKeyEvent(event.action(), event.virtualKeyCode(), event.scanCode(), event.text(),
                            event.modifiersMask() | input.modifiers(), event.timestampNanos()));
        }

        /// Gives the child focus.
        @Override
        protected void focus() {
            SetFocus.pointer(child);
        }

        /// Destroys the child HWND.
        @Override
        protected void destroySlot() {
            DestroyWindow.number(child);
        }
    }

    /// Optional presentation child, requested before the first flip-model frame for switchable windows.
    private volatile @Nullable MemorySegment renderHWND;

    /// A render worker may need the waiting platform thread to replace its child.
    private volatile @Nullable FutureTask<Boolean> pendingReset;

    @Override
    MemorySegment presentationHandle() {
        var child = renderHWND;
        return child == null ? hwnd : child;
    }

    /// Dispatches sent messages required by DXGI without consuming posted input or paint.
    @Override
    public void servicePresentationRequests() {
        loop.checkOwner();
        var request = pendingReset;
        if (request != null)
            request.run();
        try (var arena = Arena.ofConfined()) {
            PeekMessageW.exactInt(arena.allocate(Win32ABI.CURRENT.msg), NULL, 0, 0, 0);
        }
    }

    @Override
    public boolean resetPresentationSurface() {
        if (loop.isPlatformThread())
            return replaceChild();
        var task = new FutureTask<>(this::replaceChild);
        pendingReset = task;
        boolean interrupted = false;
        try {
            loop.post(task);
            while (true) {
                try {
                    return task.get();
                } catch (InterruptedException ignored) {
                    interrupted = true;
                } catch (CancellationException cancelled) {
                    return false;
                } catch (java.util.concurrent.ExecutionException failure) {
                    throw new IllegalStateException("Cannot replace presentation window", failure.getCause());
                }
            }
        } catch (IllegalStateException closedHost) {
            if (loop.isClosed())
                return false;
            throw closedHost;
        } finally {
            pendingReset = null;
            if (interrupted)
                Thread.currentThread().interrupt();
        }
    }

    /// Places the target behind native controls and preserves the parent input route.
    private boolean replaceChild() {
        requireLive();
        ensureClipChildren();
        presenter.hibernate();
        var size = metrics().physicalSize();
        var child = loop.createHandle(0, 0x54000000, "", 0, 0, size.width(), size.height(), hwnd);
        try {
            SetWindowPos.check(child, MemorySegment.ofAddress(1), 0, 0, 0, 0, 0x13);
            destroyChild();
        } catch (Throwable failure) {
            DestroyWindow.number(child);
            throw failure;
        }
        renderHWND = child;
        loop.renderChildren.put(child.address(), this);
        return true;
    }

    /// Tracks the actual client extent after DPI and size changes while staying behind native slots.
    void resizeChild() {
        var child = renderHWND;
        if (child == null)
            return;
        var size = metrics().physicalSize();
        SetWindowPos.check(child, MemorySegment.ofAddress(1), 0, 0, size.width(), size.height(), 0x10);
    }

    /// Detaches the child before releasing the owning HWND.
    private void destroyChild() {
        var child = renderHWND;
        if (child == null)
            return;
        loop.renderChildren.remove(child.address());
        renderHWND = null;
        DestroyWindow.check(child);
    }
}
