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

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.DesktopRobotInput;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.function.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// AppKit owns the process main thread.
@NotNullByDefault
@SuppressWarnings({ "try", "exports" })
public final class MacOSPlatformHost implements PlatformHost {
    /// Native dispatch loop.
    final MacOSEventLoop loop;

    /// Shared desktop services.
    final MacOSDesktop desktop;

    /// Global menu owner, allocated only for hosts that request the capability.
    private @Nullable MacOSAppMenu appMenu;
    private @Nullable Runnable quitHandler;
    private @Nullable MacOSRobot robot;

    /// AppKit screen coordinates.
    final MacOSDisplays displays = new MacOSDisplays();

    /// Independent of window lifetimes.
    final MemorySegment screenObserver;
    private final MemorySegment previousMenu;

    /// Live windows and panels.
    final Set<MacOSSurface> surfaces = new LinkedHashSet<>();

    /// Prevents duplicate disposal.
    private boolean closed;

    /// Callback failure sink.
    private @Nullable Consumer<Throwable> handler;

    public static boolean isAvailable() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac")
                && ValueLayout.ADDRESS.byteSize() == 8;
    }

    public static void runOnMainThread(Runnable start) {
        if (!isAvailable())
            throw new UnsupportedOperationException("Requires 64-bit macOS");
        if (mainThread()) {
            start.run();
            return;
        }
        // FFM attaches the JVM launcher's main thread as a daemon.
        var finished = new java.util.concurrent.CompletableFuture<Void>();
        var loader = Thread.currentThread().getContextClassLoader();
        dispatchToMain(() -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(loader);
                start.run();
            } finally {
                finished.complete(null);
                thread.setContextClassLoader(previous);
            }
        });
        Thread.ofPlatform().daemon(false).name("Glass AppKit shutdown waiter").start(finished::join);
    }

    /// Validates Thread 0 before initializing AppKit.
    public MacOSPlatformHost() {
        if (!isAvailable())
            throw new UnsupportedOperationException("Requires 64-bit macOS");
        if (!mainThread())
            throw new IllegalStateException("AppKit requires the process main thread");
        try (var scope = pool()) {
            var app = ptr(cls("NSApplication"), "sharedApplication");
            loop = new MacOSEventLoop(app);
            msg("bl", app, "setActivationPolicy:", 0L);
            MacOSClasses.install();
            screenObserver = ptr(cls("PureFXScreenObserver"), "new");
            previousMenu = ptr(ptr(app, "mainMenu"), "retain");
            var bar = ptr(cls("NSMenu"), "new");
            menu(bar, "PureFX", "About PureFX", "orderFrontStandardAboutPanel:", "", "Hide PureFX", "hide:", "h",
                    "Quit PureFX", "quitRequested:", "q");
            menu(bar, "Edit", "Cut", "cut:", "x", "Copy", "copy:", "c", "Paste", "paste:", "v", "Select All",
                    "selectAll:", "a");
            send(app, "setMainMenu:", bar);
            send(bar, "release");
            send(app, "finishLaunching");
            desktop = new MacOSDesktop(this);
            MacOSClasses.SCREEN_OBSERVERS.put(screenObserver.address(), this);
            if (ptr(app, "delegate").address() == 0)
                send(app, "setDelegate:", screenObserver);
            send(ptr(cls("NSNotificationCenter"), "defaultCenter"), "addObserver:selector:name:object:", screenObserver,
                    sel("screensChanged:"), notificationName("NSApplicationDidChangeScreenParametersNotification"),
                    NULL);
            send(ptr(cls("NSNotificationCenter"), "defaultCenter"), "addObserver:selector:name:object:", screenObserver,
                    sel("appearanceChanged:"), notificationName("NSSystemColorsDidChangeNotification"), NULL);
        }
    }

    /// Adds responder-chain commands.
    private void menu(MemorySegment bar, String title, String... items) {
        var item = ptr(bar, "addItemWithTitle:action:keyEquivalent:", str(title), NULL, str(""));
        var menu = ptr(ptr(cls("NSMenu"), "alloc"), "initWithTitle:", str(title));
        for (int i = 0; i < items.length; i += 3) {
            var command = ptr(menu, "addItemWithTitle:action:keyEquivalent:",
                    str(items[i]), sel(items[i + 1]), str(items[i + 2]));
            if (items[i + 1].equals("quitRequested:"))
                send(command, "setTarget:", screenObserver);
        }
        send(item, "setSubmenu:", menu);
        send(menu, "release");
    }

    public int startDrag(DataTransfer data, int actions) {
        if (!loop.isPlatformThread())
            throw new IllegalStateException("Expected AppKit thread");
        try (var scope = pool()) {
            var event = ptr(loop.app, "currentEvent");
            if (event.address() == 0)
                return 0;
            long window = ptr(event, "window").address();
            for (var surface : surfaces) {
                if (surface.window.address() == window)
                    return surface.input.startDrag(event, data, actions);
            }
            return 0;
        }
    }

    public void setQuitHandler(Runnable handler) {
        quitHandler = handler;
    }

    void requestQuit() {
        if (quitHandler != null)
            loop.post(quitHandler);
    }

    /// Installs diagnostics for exceptions crossing into native dispatch.
    public void setUncaughtUpcallHandler(@Nullable Consumer<Throwable> handler) {
        this.handler = handler;
    }

    /// Prevents user exceptions from unwinding through AppKit.
    void report(Throwable ex) {
        try {
            if (handler != null)
                handler.accept(ex);
            else
                ex.printStackTrace();
        } catch (Throwable ignored) {
            /* The native stack must always regain control. */ }
    }

    /// Stable host name.
    @Override
    public String name() {
        return "macos";
    }

    /// Main thread dispatcher.
    @Override
    public HostEventLoop eventLoop() {
        return loop;
    }

    /// Monotonic time.
    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    /// Creates a hidden native window.
    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        if (!loop.isPlatformThread())
            throw new IllegalStateException("Expected AppKit thread");
        return new MacOSWindowSurface(this, descriptor);
    }

    /// Host services.
    @Override
    public <C> @Nullable C queryCapability(Class<C> type) {
        if (closed)
            return null;
        if (type == AppMenuCapability.class) {
            if (appMenu == null)
                appMenu = new MacOSAppMenu(this);
            return type.cast(appMenu);
        }
        if (type == DesktopRobotInput.class) {
            if (robot == null)
                robot = new MacOSRobot();
            return type.cast(robot);
        }
        if (type == DisplayTopologyCapability.class)
            return type.cast(displays);
        if (type == org.glavo.purefx.internal.glass.spi.capture.ScreenCaptureCapability.class)
            return type.cast(new MacOSScreenCapture(displays));
        return type.isInstance(desktop) ? type.cast(desktop) : null;
    }

    /// Closes panels before owner resources.
    @Override
    public void close() {
        if (closed)
            return;
        if (!loop.isPlatformThread())
            throw new IllegalStateException("Expected AppKit thread");
        closed = true;
        try (var scope = pool()) {
            for (var surface : List.copyOf(surfaces).reversed())
                surface.close();
            if (appMenu != null)
                appMenu.clearApplicationMenu();
            desktop.close();
            send(ptr(cls("NSNotificationCenter"), "defaultCenter"), "removeObserver:", screenObserver);
            if (ptr(loop.app, "delegate").address() == screenObserver.address())
                send(loop.app, "setDelegate:", NULL);
            send(loop.app, "setMainMenu:", previousMenu);
            send(previousMenu, "release");
            MacOSClasses.SCREEN_OBSERVERS.remove(screenObserver.address());
            send(screenObserver, "release");
            displays.setListener(null);
            loop.requestExit();
            // There may be no further AppKit turn to commit pending layer changes before JVM shutdown.
            send(cls("CATransaction"), "flush");
        }
    }
}
