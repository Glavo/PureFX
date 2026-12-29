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

import com.sun.glass.events.KeyEvent;
import com.sun.glass.ui.*;
import com.sun.glass.ui.headless.HeadlessApplication;
import com.sun.javafx.application.preferences.PreferenceMapping;
import javafx.scene.paint.Color;
import org.glavo.purefx.internal.glass.macos.MacOSPlatformHost;
import org.glavo.purefx.internal.glass.sdl.SDLPlatformHost;
import org.glavo.purefx.internal.glass.spi.dialog.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.web.WebPlatformHost;
import org.glavo.purefx.internal.glass.win32.Win32PlatformHost;
import org.glavo.purefx.internal.glass.win32.internal.Win32Robot;
import org.glavo.purefx.internal.glass.win32.internal.WindowInput;
import org.glavo.purefx.internal.glass.xdg.XDGPlatformHost;

import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;

final class DesktopApplication extends HeadlessApplication {
    private final String platform;
    private volatile PlatformHost host;
    private volatile boolean terminating;
    private boolean embedded;
    private final ArrayDeque<ModalLoop> loops = new ArrayDeque<>();
    private SystemAppearanceCapability appearance;
    private DisplayTopologyCapability topology;
    boolean cursorVisible = true;
    PureGlassWindow grabbed;
    org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer dropData;

    @Override
    public void setName(String name) {
        super.setName(name);
        if (host instanceof MacOSPlatformHost mac)
            mac.setApplicationName(getName());
    }

    @Override
    public void installDefaultMenus(MenuBar bar) {
        if (host instanceof MacOSPlatformHost)
            bar.add(createMenu(getName()));
    }

    DesktopApplication(String platform) {
        this.platform = platform;
    }

    static DesktopApplication current() {
        return (DesktopApplication) GetApplication();
    }

    PlatformHost host() {
        return host;
    }

    private static final class ModalLoop {
        boolean running = true;
        Object result;
    }

    private PlatformHost createSDLHost() {
        try {
            return new SDLPlatformHost();
        } catch (RuntimeException | LinkageError failure) {
            if (!System.getProperty("glass.platform", "").isBlank()) {
                throw new UnsupportedOperationException("Cannot initialize SDL3 video", failure);
            }
            // Preserve the XDG compatibility path on Haiku installations without SDL3.
            try {
                return XDGPlatformHost.create();
            } catch (RuntimeException | LinkageError fallback) {
                fallback.addSuppressed(failure);
                throw fallback;
            }
        }
    }

    @Override
    protected void runLoop(Runnable launchable) {
        embedded = Boolean.getBoolean("javafx.embed.isEventThread")
                && "FXCanvas".equals(System.getProperty("com.sun.javafx.application.type"));
        var startup = new CompletableFuture<Throwable>();
        Runnable start = () -> {
            setEventThread(Thread.currentThread());
            host = switch (platform) {
                case "win32" -> new Win32PlatformHost();
                case "macos" -> new MacOSPlatformHost();
                case "xdg" -> XDGPlatformHost.create();
                case "sdl" -> createSDLHost();
                case "web" -> new WebPlatformHost();
                default -> throw new AssertionError(platform);
            };
            try {
                var desktop = host;
                switch (desktop) {
                    case Win32PlatformHost win -> win.setUncaughtUpcallHandler(Application::reportException);
                    case MacOSPlatformHost mac -> {
                        setName(mac.bundleName());
                        mac.setUncaughtUpcallHandler(Application::reportException);
                        mac.setQuitHandler(this::notifyWillQuit);
                    }
                    case XDGPlatformHost xdg -> xdg.setUncaughtUpcallHandler(Application::reportException);
                    default -> {
                    }
                }
                topology = host.queryCapability(DisplayTopologyCapability.class);
                appearance = host.queryCapability(SystemAppearanceCapability.class);
                if (topology != null)
                    topology.setListener(Screen::notifySettingsChanged);
                if (appearance != null)
                    appearance.setListener(_ -> notifyPreferencesChanged(getPlatformPreferences()));
                if (embedded) {
                    // SWT owns the UI thread and dispatches native events.
                    launchable.run();
                    return;
                }
                host.eventLoop().post(() -> {
                    startup.complete(null);
                    launchable.run();
                });
                host.eventLoop().runLoop();
            } finally {
                if (!embedded)
                    closeHost();
            }
        };
        if (embedded) {
            start.run();
            return;
        }

        // Propagate failures before QuantumToolkit starts waiting for its launch callback.
        Runnable run = () -> {
            try {
                start.run();
                startup.complete(new IllegalStateException("Glass event loop exited before startup"));
            } catch (RuntimeException | Error failure) {
                if (!startup.complete(failure))
                    throw failure;
            }
        };
        if (platform.equals("macos") || platform.equals("sdl") && MacOSPlatformHost.isAvailable())
            MacOSPlatformHost.runOnMainThread(run);
        else
            Thread.ofPlatform().stackSize(8L << 20).name("Glass " + platform).start(run);
        switch (startup.join()) {
            case null -> { }
            case RuntimeException failure -> throw failure;
            case Error failure -> throw failure;
            default -> throw new AssertionError();
        }
    }

    @Override
    public boolean dispatchEmbeddedEvents() {
        if (!embedded || terminating || !(host instanceof XDGPlatformHost xdg))
            return false;
        xdg.dispatchPending();
        return !terminating;
    }

    private void closeHost() {
        // A failed event loop can reach here without a termination request.
        terminating = true;
        try {
            host.close();
        } finally {
            super.finishTerminating();
        }
    }

    @Override
    protected void finishTerminating() {
        if (host == null) {
            super.finishTerminating();
            return;
        }
        terminating = true;
        if (appearance != null)
            appearance.setListener(null);
        if (topology != null)
            topology.setListener(null);
        if (embedded)
            closeHost();
        else
            host.eventLoop().requestExit();
    }

    @Override
    protected void _invokeLater(Runnable runnable) {
        if (terminating)
            return;
        if (host == null)
            super._invokeLater(runnable);
        else
            host.eventLoop().post(runnable);
    }

    @Override
    protected void _invokeAndWait(Runnable runnable) {
        if (host == null) {
            super._invokeAndWait(runnable);
            return;
        }
        if (terminating)
            return;
        var task = new FutureTask<Void>(runnable, null);
        host.eventLoop().post(task);
        try {
            task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException e) {
            reportException(e.getCause());
        }
    }

    @Override
    protected Object _enterNestedEventLoop() {
        if (host == null)
            return super._enterNestedEventLoop();
        ModalLoop frame = new ModalLoop();
        loops.push(frame);
        try {
            host.eventLoop().runNestedLoop(() -> frame.running && !terminating);
            return frame.result;
        } finally {
            loops.pop();
        }
    }

    @Override
    protected void _leaveNestedEventLoop(Object value) {
        if (host == null) {
            super._leaveNestedEventLoop(value);
            return;
        }
        var frame = loops.element();
        frame.result = value;
        frame.running = false;
        host.eventLoop().wakeUp();
    }

    <T> T await(CompletableFuture<T> future) {
        if (!future.isDone()) {
            var loop = host.eventLoop();
            future.whenComplete((_, _) -> loop.wakeUp());
            loop.runNestedLoop(() -> !future.isDone() && !terminating);
        }
        return future.isDone() ? future.join() : null;
    }

    @Override
    public Window createWindow(Window owner, Screen screen, int mask) {
        return host == null ? super.createWindow(owner, screen, mask) : new PureGlassWindow(owner, screen, mask);
    }

    @Override
    public View createView() {
        return host == null ? super.createView() : new DesktopView();
    }

    @Override
    public Timer createTimer(Runnable runnable) {
        return host == null ? super.createTimer(runnable) : new DesktopTimer(host.eventLoop(), runnable);
    }

    @Override
    public GlassRobot createRobot() {
        if (host == null)
            return super.createRobot();
        return host instanceof Win32PlatformHost ? new Win32Robot() : new DesktopRobot(this);
    }

    @Override
    protected Screen[] staticScreen_getScreens() {
        if (topology == null || topology.displays().isEmpty())
            return super.staticScreen_getScreens();
        return topology.displays().stream().sorted(Comparator.comparing(DisplayInfo::primary).reversed())
                .map(display -> {
                    var bounds = display.logicalBounds();
                    var work = display.logicalWorkArea();
                    var pixels = display.physicalBounds();
                    float scale = display.scaleFactor();
                    return new Screen(display.displayID(), 32,
                            Math.round(bounds.x()), Math.round(bounds.y()), Math.round(bounds.width()),
                            Math.round(bounds.height()),
                            pixels.x(), pixels.y(), pixels.width(), pixels.height(),
                            Math.round(work.x()), Math.round(work.y()), Math.round(work.width()),
                            Math.round(work.height()),
                            96, 96, scale, scale, scale, scale);
                }).toArray(Screen[]::new);
    }

    private List<File> choose(Window owner, String folder, String name, String title, FileDialogMode mode,
            List<org.glavo.purefx.internal.glass.spi.dialog.FileFilter> filters) {
        var service = host == null ? null : host.queryCapability(FileDialogCapability.class);
        if (service == null)
            return List.of();
        var request = new FileDialogRequest(mode, title == null ? "" : title,
                folder == null || folder.isBlank() ? null : Path.of(folder), name, filters);
        var selected = await(service.showFileDialog(owner instanceof PureGlassWindow w ? w.surface : null, request));
        return selected == null ? List.of() : selected.stream().map(Path::toFile).toList();
    }

    @Override
    protected CommonDialogs.FileChooserResult staticCommonDialogs_showFileChooser(
            Window owner, String folder, String name, String title, int type, boolean multiple,
            CommonDialogs.ExtensionFilter[] extensions, int index) {
        var filters = new ArrayList<org.glavo.purefx.internal.glass.spi.dialog.FileFilter>();
        if (extensions != null) {
            for (int i = 0; i < extensions.length; i++) {
                var filter = extensions[(i + Math.max(index, 0)) % extensions.length];
                var suffixes = filter.getExtensions().stream().map(ext -> ext.startsWith("*.") ? ext.substring(2) : ext)
                        .filter(ext -> ext.matches("(?i)[a-z0-9][a-z0-9_+-]*(\\.[a-z0-9][a-z0-9_+-]*)*")).toList();
                if (!suffixes.isEmpty())
                    filters.add(new FileFilter(filter.getDescription(), suffixes));
            }
        }
        var mode = type == CommonDialogs.Type.SAVE ? FileDialogMode.SAVE_FILE
                : multiple ? FileDialogMode.OPEN_MULTIPLE : FileDialogMode.OPEN_FILE;
        var files = choose(owner, folder, name, title, mode, filters);
        return new CommonDialogs.FileChooserResult(files,
                extensions != null && index >= 0 && index < extensions.length ? extensions[index] : null);
    }

    @Override
    protected File staticCommonDialogs_showFolderChooser(Window owner, String folder, String title) {
        return choose(owner, folder, null, title, FileDialogMode.SELECT_DIRECTORY, List.of()).stream().findFirst()
                .orElse(null);
    }

    @Override
    protected void _showDocument(String uri) {
        var desktop = host.queryCapability(DesktopLaunchCapability.class);
        if (desktop == null)
            return;
        URI target = URI.create(uri);
        if ("file".equalsIgnoreCase(target.getScheme()))
            desktop.openPath(Path.of(target));
        else
            desktop.openURI(target);
    }

    @Override
    protected boolean _supportsInputMethods() {
        return host != null;
    }

    @Override
    protected boolean _supportsSystemMenu() {
        return host instanceof MacOSPlatformHost;
    }

    @Override
    protected boolean _supportsExtendedWindows() {
        return host != null && !(host instanceof SDLPlatformHost);
    }

    @Override
    protected boolean _supportsTransparentWindows() {
        return host instanceof WebPlatformHost
                || host instanceof XDGPlatformHost xdg && xdg.supportsTransparentWindows();
    }

    @Override
    protected boolean supportsTransparentPopups() {
        return host instanceof Win32PlatformHost || _supportsTransparentWindows();
    }

    @Override
    protected boolean supportsShapedWindows() {
        return host instanceof XDGPlatformHost xdg && xdg.usesWindowShape();
    }

    @Override
    public boolean shouldUpdateWindow() {
        return host instanceof Win32PlatformHost || supportsShapedWindows();
    }

    @Override
    protected int _isKeyLocked(int keyCode) {
        return switch (host) {
            case Win32PlatformHost win -> WindowInput.keyLockState(keyCode);
            case MacOSPlatformHost mac -> mac.keyLockState(keyCode);
            case XDGPlatformHost xdg -> xdg.keyLockState(keyCode);
            case null, default -> KeyEvent.KEY_LOCK_UNKNOWN;
        };
    }

    @Override
    protected int _getKeyCodeForChar(char c, int hint) {
        return host instanceof Win32PlatformHost
                ? WindowInput.keyForChar(c, hint) : DesktopKeymap.keyForChar(c, hint);
    }

    @Override
    public Cursor createCursor(int x, int y, Pixels pixels) {
        return new DesktopCursor(x, y, pixels);
    }

    @Override
    protected Size staticCursor_getBestSize(int width, int height) {
        return new Size(Math.clamp(width, 1, 256), Math.clamp(height, 1, 256));
    }

    @Override
    protected void staticCursor_setVisible(boolean visible) {
        cursorVisible = visible;
        for (Window window : Window.getWindows()) {
            if (window instanceof PureGlassWindow w)
                w.showCursor(visible);
        }
    }

    @Override
    public Accessible createAccessible() {
        return new DesktopAccessible();
    }

    @Override
    public Map<String, Object> getPlatformPreferences() {
        if (appearance == null)
            return Map.of();
        var state = appearance.currentAppearance();
        boolean dark = state.colorScheme() == ColorScheme.DARK;
        int accent = state.accentARGB() == null ? 0x0067c0 : state.accentARGB();
        return Map.of("purefx.background", dark ? Color.BLACK : Color.WHITE,
                "purefx.foreground", dark ? Color.WHITE : Color.BLACK,
                "purefx.accent", Color.rgb(accent >> 16 & 255, accent >> 8 & 255, accent & 255),
                "purefx.highContrast", state.highContrast(), "purefx.reducedMotion", state.reducedMotion());
    }

    @Override
    public Map<String, Class<?>> getPlatformKeys() {
        return Map.of("purefx.background", Color.class, "purefx.foreground", Color.class, "purefx.accent", Color.class,
                "purefx.highContrast", Boolean.class, "purefx.reducedMotion", Boolean.class);
    }

    @Override
    public Map<String, PreferenceMapping<?, ?>> getPlatformKeyMappings() {
        return Map.of("purefx.background", new PreferenceMapping<>("backgroundColor", Color.class),
                "purefx.foreground", new PreferenceMapping<>("foregroundColor", Color.class),
                "purefx.accent", new PreferenceMapping<>("accentColor", Color.class),
                "purefx.reducedMotion", new PreferenceMapping<>("reducedMotion", Boolean.class));
    }
}
