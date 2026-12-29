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

import com.sun.glass.events.KeyEvent;
import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.DesktopRobotInput;
import org.glavo.purefx.internal.glass.macos.internal.MacOSMenuShortcut;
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
    private final MemorySegment defaultMenu;
    private final @Nullable String bundleName;
    private String applicationName;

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
            loop = new MacOSEventLoop(app, this::report);
            msg("bl", app, "setActivationPolicy:", 0L);
            MacOSClasses.install();
            screenObserver = ptr(cls("PureFXScreenObserver"), "new");
            previousMenu = ptr(ptr(app, "mainMenu"), "retain");
            var bundle = ptr(cls("NSBundle"), "mainBundle");
            var displayName = ptr(bundle, "objectForInfoDictionaryKey:", str("CFBundleDisplayName"));
            if (displayName.address() == 0)
                displayName = ptr(bundle, "objectForInfoDictionaryKey:", str("CFBundleName"));
            bundleName = displayName.address() == 0 ? null : text(displayName);
            applicationName = Objects.requireNonNullElse(bundleName, "java");
            defaultMenu = ptr(cls("NSMenu"), "new");
            menu(defaultMenu, applicationName, applicationCommands(applicationName));
            menu(defaultMenu, "Edit", List.of(
                    new MenuCommand("Cut", "cut:", "Cmd+X"),
                    new MenuCommand("Copy", "copy:", "Cmd+C"),
                    new MenuCommand("Paste", "paste:", "Cmd+V"),
                    new MenuCommand("Select All", "selectAll:", "Cmd+A")));
            send(app, "setMainMenu:", defaultMenu);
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

    public int keyLockState(int keyCode) {
        if (keyCode != KeyEvent.VK_CAPS_LOCK)
            return KeyEvent.KEY_LOCK_UNKNOWN;
        long flags = number(cls("NSEvent"), "modifierFlags");
        return (flags & (1L << 16)) != 0 ? KeyEvent.KEY_LOCK_ON : KeyEvent.KEY_LOCK_OFF;
    }

    public @Nullable String bundleName() {
        return bundleName;
    }

    public void setApplicationName(String name) {
        if (name.equals(applicationName))
            return;
        try (var scope = pool()) {
            // A custom menu bar copies the application menu and restores the original on removal.
            var active = ptr(loop.app, "mainMenu");
            renameApplication(defaultMenu, name);
            if (active.address() != defaultMenu.address())
                renameApplication(active, name);
            applicationName = name;
        }
    }

    private void renameApplication(MemorySegment bar, String name) {
        var item = ptr(ptr(bar, "itemArray"), "firstObject");
        var menu = ptr(item, "submenu");
        send(item, "setTitle:", str(name));
        send(menu, "setTitle:", str(name));
        for (String prefix : List.of("About ", "Hide ", "Quit ")) {
            var command = ptr(menu, "itemWithTitle:", str(prefix + applicationName));
            send(command, "setTitle:", str(prefix + name));
        }
    }

    public record MenuCommand(String title, String selector, String shortcut) {
        private static final MenuCommand SEPARATOR = new MenuCommand("", "", "");
    }

    public static List<MenuCommand> applicationCommands(String name) {
        return List.of(
                new MenuCommand("About " + name, "orderFrontStandardAboutPanel:", ""),
                MenuCommand.SEPARATOR,
                new MenuCommand("Hide " + name, "hide:", "Cmd+H"),
                new MenuCommand("Hide Others", "hideOtherApplications:", "Cmd+Option+H"),
                new MenuCommand("Show All", "unhideAllApplications:", ""),
                MenuCommand.SEPARATOR,
                new MenuCommand("Quit " + name, "quitRequested:", "Cmd+Q"));
    }

    private void menu(MemorySegment bar, String title, List<MenuCommand> items) {
        var item = ptr(bar, "addItemWithTitle:action:keyEquivalent:", str(title), NULL, str(""));
        var menu = ptr(ptr(cls("NSMenu"), "alloc"), "initWithTitle:", str(title));
        for (var entry : items) {
            if (entry == MenuCommand.SEPARATOR) {
                send(menu, "addItem:", ptr(cls("NSMenuItem"), "separatorItem"));
                continue;
            }
            var key = MacOSMenuShortcut.parse(entry.shortcut());
            var command = ptr(menu, "addItemWithTitle:action:keyEquivalent:",
                    str(entry.title()), sel(entry.selector()), str(key.key()));
            msg("vl", command, "setKeyEquivalentModifierMask:", key.modifiers());
            if (entry.selector().equals("quitRequested:"))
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
            send(defaultMenu, "release");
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
