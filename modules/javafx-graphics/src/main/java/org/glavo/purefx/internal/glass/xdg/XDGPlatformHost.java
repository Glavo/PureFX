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

package org.glavo.purefx.internal.glass.xdg;

import com.sun.glass.events.KeyEvent;
import org.glavo.purefx.internal.glass.xdg.internal.portal.PortalDesktopLaunch;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandHost;
import org.glavo.purefx.internal.glass.xdg.internal.xcb.XCBHost;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusConnection;
import org.glavo.purefx.internal.glass.xdg.internal.portal.PortalAppearance;
import org.glavo.purefx.internal.glass.xdg.internal.portal.PortalFileDialog;
import org.glavo.purefx.internal.glass.spi.dialog.FileDialogCapability;
import java.io.IOException;
import org.glavo.purefx.internal.glass.spi.clipboard.ClipboardCapability;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.spi.surface.WindowSurface;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Platform-thread owner of one native XDG display connection.
@SuppressWarnings("exports")
@NotNullByDefault
public final class XDGPlatformHost implements PlatformHost {
    /// Shared queue and file descriptor monitor.
    private final XDGEventLoop loop;

    /// Selected native transport.
    private final XDGDisplay display;

    /// Screen snapshots for the selected transport.
    private final org.glavo.purefx.internal.glass.spi.capture.ScreenCaptureCapability capture;

    /// Optional desktop session shared by the portal clients.
    private final @Nullable DBusConnection bus;

    /// User preference subscription.
    private final PortalAppearance appearance;

    /// Desktop shell actions.
    private final PortalDesktopLaunch desktop;

    /// Asynchronous file chooser.
    private final PortalFileDialog dialogs;

    /// Guards repeated closure.
    private boolean closed;

    public static XDGPlatformHost create() {
        var backend = XDGDisplayBackend.valueOf(
                System.getProperty("purefx.xdg.backend", "auto").toUpperCase(java.util.Locale.ROOT));
        try {
            return new XDGPlatformHost(backend);
        } catch (RuntimeException | LinkageError ex) {
            throw new UnsupportedOperationException("Unable to open XDG display (" + backend
                    + "); pass -Dglass.platform=headless for offscreen rendering", ex);
        }
    }

    private static boolean available() {
        String os = System.getProperty("os.name");
        return java.lang.foreign.ValueLayout.ADDRESS.byteSize() == 8
                && ("Linux".equalsIgnoreCase(os) || "FreeBSD".equalsIgnoreCase(os))
                && (!System.getenv().getOrDefault("WAYLAND_DISPLAY", "").isBlank()
                        || !System.getenv().getOrDefault("DISPLAY", "").isBlank());
    }

    /// Prefers Wayland, then X11.
    public XDGPlatformHost() {
        this(XDGDisplayBackend.AUTO);
    }

    /// Explicit protocols never fall back to a different window system.
    public XDGPlatformHost(XDGDisplayBackend backend) {
        Objects.requireNonNull(backend);
        if (!available()) {
            throw new UnsupportedOperationException("Requires 64-bit XDG and WAYLAND_DISPLAY or DISPLAY");
        }
        loop = new XDGEventLoop();
        @Nullable
        XDGDisplay connected = null;
        @Nullable
        DBusConnection sessionBus = null;
        try {
            connected = connect(backend);
            loop.attach(connected);
            sessionBus = session();
            display = connected;
            if (connected instanceof XCBHost xcb)
                xcb.attachSession(sessionBus);
            bus = sessionBus;
            desktop = new PortalDesktopLaunch(sessionBus);
            appearance = new PortalAppearance(sessionBus, loop::post);
            dialogs = new PortalFileDialog(sessionBus);
            capture = connected instanceof WaylandHost
                    ? new org.glavo.purefx.internal.glass.xdg.internal.portal.PortalScreenshot(sessionBus,
                            connected.topology())
                    : new org.glavo.purefx.internal.glass.xdg.internal.xcb.XCBScreenCapture(connected.topology());
        } catch (RuntimeException | Error failure) {
            if (connected != null) {
                try {
                    connected.close();
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            if (sessionBus != null) {
                try {
                    sessionBus.close();
                } catch (RuntimeException | Error cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            loop.close();
            throw failure;
        }
    }

    /// Minimal desktops need neither a session bus nor a portal service.
    private static @Nullable DBusConnection session() {
        @Nullable
        String address = System.getenv("DBUS_SESSION_BUS_ADDRESS");
        if (address == null || address.isBlank())
            return null;
        try {
            return DBusConnection.connect(address);
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /// Preserves both startup failures when a dual session is unavailable.
    private XDGDisplay connect(XDGDisplayBackend backend) {
        if (backend == XDGDisplayBackend.X11)
            return new XCBHost(loop);
        if (backend == XDGDisplayBackend.WAYLAND)
            return new WaylandHost(loop);
        if (System.getenv().getOrDefault("WAYLAND_DISPLAY", "").isBlank())
            return new XCBHost(loop);
        try {
            return new WaylandHost(loop);
        } catch (RuntimeException | LinkageError wayland) {
            if (System.getenv().getOrDefault("DISPLAY", "").isBlank())
                throw wayland;
            try {
                return new XCBHost(loop);
            } catch (RuntimeException | LinkageError x11) {
                x11.addSuppressed(wayland);
                throw x11;
            }
        }
    }

    /// Returns the performed action after native drag completion or cancellation.
    public int startDrag(DataTransfer data, int actions) {
        loop.check();
        if (closed || data.mimeTypes().isEmpty() || (actions & 7) == 0)
            return 0;
        return display.startDrag(data, actions);
    }

    public int keyLockState(int keyCode) {
        loop.check();
        return closed ? KeyEvent.KEY_LOCK_UNKNOWN : display.keyLockState(keyCode);
    }

    /// The connected protocol, never AUTO.
    public XDGDisplayBackend activeBackend() {
        return display instanceof WaylandHost ? XDGDisplayBackend.WAYLAND : XDGDisplayBackend.X11;
    }

    public boolean usesWindowShape() {
        return display instanceof XCBHost xcb && xcb.usesWindowShape();
    }

    public boolean supportsTransparentWindows() {
        return display instanceof WaylandHost || display instanceof XCBHost xcb && xcb.supportsTransparentWindows();
    }

    /// Includes the selected window system.
    @Override
    public String name() {
        return display instanceof WaylandHost ? "xdg-wayland" : "xdg-x11";
    }

    /// Monotonic clock.
    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    /// Platform loop.
    @Override
    public HostEventLoop eventLoop() {
        return loop;
    }

    /// Dispatches pending display events and timers on the embedding UI thread.
    public void dispatchPending() {
        loop.dispatchPending();
    }

    /// Creates a hidden window on the platform thread.
    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        loop.check();
        if (closed)
            throw new IllegalStateException("Display closed");
        return display.createWindow(descriptor);
    }

    /// Replaces the observer for failures caught at the callback boundary.
    public void setUncaughtUpcallHandler(@Nullable Consumer<Throwable> handler) {
        loop.check();
        loop.handler(handler);
    }

    /// Exposes protocol clipboard services and shared desktop portals.
    @Override
    public <C> @Nullable C queryCapability(Class<C> type) {
        if (closed)
            return null;
        if (type == org.glavo.purefx.internal.glass.DesktopRobotInput.class && display instanceof XCBHost xcb)
            return type.cast(xcb.robotInput());
        if (type == org.glavo.purefx.internal.glass.spi.host.DisplayTopologyCapability.class)
            return type.cast(display.topology());
        if (type == org.glavo.purefx.internal.glass.spi.capture.ScreenCaptureCapability.class)
            return type.cast(capture);
        if (type == org.glavo.purefx.internal.glass.spi.host.DesktopLaunchCapability.class)
            return type.cast(desktop);
        if (type == FileDialogCapability.class)
            return type.cast(dialogs);
        if (type == SystemAppearanceCapability.class)
            return type.cast(appearance);
        return type == ClipboardCapability.class ? type.cast(display) : null;
    }

    /// Disconnects the display and releases the poll descriptor.
    @Override
    public void close() {
        loop.check();
        if (closed)
            return;
        closed = true;
        display.topology().setListener(null);
        try {
            display.close();
        } finally {
            if (bus != null)
                bus.close();
            loop.close();
        }
    }
}
