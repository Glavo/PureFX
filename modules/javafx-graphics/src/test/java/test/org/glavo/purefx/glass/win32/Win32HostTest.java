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

package test.org.glavo.purefx.glass.win32;

import javafx.scene.input.KeyCode;
import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.win32.Win32PlatformHost;
import org.glavo.purefx.internal.glass.win32.internal.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.io.InputStreamReader;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class Win32HostTest {
    @Test
    void sdkLayoutsForBothDataModels() {
        var x86 = Win32ABI.of(4);
        var x64 = Win32ABI.of(8);
        assertEquals(48, x86.wndClass.byteSize());
        assertEquals(80, x64.wndClass.byteSize());
        assertEquals(28, x86.msg.byteSize());
        assertEquals(48, x64.msg.byteSize());
        assertEquals(64, x86.paint.byteSize());
        assertEquals(72, x64.paint.byteSize());
        assertEquals(88, x86.openFile.byteSize());
        assertEquals(152, x64.openFile.byteSize());
        assertEquals(36, Win32ABI.offset(x86.wndClass, "lpszMenuName"));
        assertEquals(56, Win32ABI.offset(x64.wndClass, "lpszMenuName"));
        assertEquals(ValueLayout.ADDRESS.byteSize(), Win32ABI.CURRENT.ptrSize);
        assertThrows(IllegalArgumentException.class, () -> Win32ABI.of(2));
        if (ValueLayout.ADDRESS.byteSize() == 8)
            assertEquals(0, WindowsABI.options().length);
        else if (WindowsABI.isSupported())
            assertEquals(1, WindowsABI.options().length);
        else
            assertThrows(UnsupportedOperationException.class, WindowsABI::options);
    }

    @Test
    void nonClientMetricsLayout() {
        var metrics = Win32ABI.NON_CLIENT_METRICS;
        assertEquals(504, metrics.byteSize());
        assertEquals(500, Win32ABI.offset(metrics, "iPaddedBorderWidth"));
        assertEquals(436, metrics.byteOffset(groupElement("lfMessageFont"), groupElement("lfFaceName")));
    }

    @Test
    void optionalSymbolsDoNotRequireNativeAccess() {
        assertTrue(Win32EventLoop.optionalSymbols().containsAll(List.of("GetDpiForMonitor", "GetDpiForWindow",
                "SetProcessDpiAwarenessContext", "SetProcessDpiAwareness", "SetProcessDPIAware", "SetWindowTheme",
                "DwmSetWindowAttribute", "RegisterTouchWindow", "UiaReturnRawElementProvider", "timeBeginPeriod")));
        assertFalse(Win32EventLoop.optionalSymbols().contains("GetMessageW"));
    }

    @Test
    void inputUsesGlassCodesAndFractionalWheelUnits() {
        for (var code : List.of(KeyCode.ENTER, KeyCode.INSERT, KeyCode.DELETE, KeyCode.COMMA, KeyCode.SLASH,
                KeyCode.F13, KeyCode.F24, KeyCode.WINDOWS, KeyCode.OPEN_BRACKET, KeyCode.A, KeyCode.UP)) {
            assertEquals(code.getCode(), WindowInput.glassKey(Win32Robot.virtualKey(code)), code.name());
        }
        assertEquals(13, Win32Robot.virtualKey(KeyCode.ENTER));
        var scroll = WindowInput.wheel(false, -60L << 16, 1, 2, 1, 2);
        assertEquals(24, scroll.scrollDeltaY());
        assertTrue(scroll.preciseScroll());
        var wheel = WindowInput.wheel(true, 120L << 16, 1, 2, 1, 2);
        assertEquals(48, wheel.scrollDeltaX());
        assertFalse(wheel.preciseScroll());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void lockKeyStateUsesOnlyTheToggleBit() {
        assumeTrue(WindowsABI.isSupported());
        for (var code : List.of(KeyCode.CAPS, KeyCode.NUM_LOCK)) {
            int state = WindowInput.keyLockState(code.getCode());
            assertTrue(state == 0 || state == 1);
        }
        assertEquals(-1, WindowInput.keyLockState(KeyCode.A.getCode()));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void registryEnumeratesInstalledFonts() {
        assumeTrue(WindowsABI.isSupported());
        var fonts = Win32Registry.installedFontFiles();
        assertFalse(fonts.isEmpty());
        assertTrue(fonts.containsKey("segoe ui") || fonts.containsKey("arial") || fonts.containsKey("consolas"));
        for (var path : fonts.values()) {
            String lower = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
            assertTrue(lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc")
                    || lower.endsWith(".otc") || lower.endsWith(".woff") || lower.endsWith(".woff2")
                    || lower.endsWith(".dfont"), () -> "Unexpected font path: " + path);
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void nativeFontDiscoveryFindsFacesAndFallbacks() {
        assumeTrue(WindowsABI.isSupported());
        var result = Win32FontDiscovery.discover();
        assertNotNull(result);
        assertFalse(result.faces().isEmpty());
        assertFalse(result.fallbacks().isEmpty());
        assertTrue(result.faces().stream().anyMatch(e -> e.familyName().equalsIgnoreCase("Segoe UI")
                || e.familyName().equalsIgnoreCase("Arial")));
    }

    @Test
    void foreignMetadataMatchesReachabilityManifest() throws Exception {
        String resource = "/META-INF/native-image/org.glavo.purefx/javafx-graphics/reachability-metadata.json";
        String manifest;
        try (var stream = Win32HostTest.class.getResourceAsStream(resource)) {
            assertNotNull(stream, resource);
            manifest = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        String normalizedManifest = manifest.replaceAll("\\s+", "");
        Pattern entryPattern = Pattern.compile("\\{\"returnType\":[^}]+}");
        var generated = Win32EventLoop.foreignMetadata();
        var matcher = entryPattern.matcher(generated);
        var entries = new HashSet<String>();
        while (matcher.find()) {
            String normalized = matcher.group().replaceAll("\\s+", "");
            entries.add(normalized);
            assertTrue(normalizedManifest.contains(normalized),
                    () -> "Missing reachability-metadata.json entry: " + normalized);
        }
        assertFalse(entries.isEmpty());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void robotRejectsCallsOutsideTheGlassThreadBeforeNativeAccess() {
        var robot = new Win32Robot();
        assertThrows(IllegalStateException.class, robot::create);
        assertThrows(IllegalStateException.class, () -> robot.keyPress(KeyCode.UNDEFINED));
        assertThrows(IllegalStateException.class, robot::mousePress);
        assertThrows(IllegalStateException.class, robot::mouseRelease);
        assertThrows(IllegalStateException.class, () -> robot.getScreenCapture(0, 0, 0, 0, new int[0], false));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void undecoratedWindowHasNoNativeResizeFrame() {
        assumeTrue(WindowsABI.isSupported());
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("PureFX", new Size(320, 200), true, false));
            assertEquals(0, window.clientX());
            assertEquals(0, window.clientY());
            window.setResizable(false);
            window.setResizable(true);
            assertEquals(0, window.clientX());
            assertEquals(0, window.clientY());
            window.close();
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void nestedLoopReturnsBeforeTheNextBatchedTask() {
        assumeTrue(WindowsABI.isSupported());
        try (var host = new Win32PlatformHost()) {
            var loop = host.eventLoop();
            var steps = new ArrayList<Integer>();
            // Saturate the mailbox so the exit and following task share a wakeup.
            for (int i = 0; i < 254; i++) {
                loop.post(() -> {});
            }
            loop.post(() -> {
                loop.runNestedLoop(steps::isEmpty);
                steps.add(2);
            });
            loop.post(() -> steps.add(1));
            loop.post(() -> {
                steps.add(3);
                loop.requestExit();
            });
            loop.scheduleAt(System.nanoTime() + 5_000_000_000L, loop::requestExit);
            loop.runLoop();
            assertEquals(List.of(1, 2, 3), steps);
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void hiddenWindowAcceptsFramesAndNestedEventsWithoutOwningApplicationExit() {
        assumeTrue(WindowsABI.isSupported());
        try (var host = new Win32PlatformHost()) {
            var failures = new ArrayList<Throwable>();
            host.setUncaughtUpcallHandler(failures::add);
            var loop = host.eventLoop();
            var window = host.createWindow(new WindowDescriptor("PureFX", new Size(320, 200), true, true));
            var handles = window.queryCapability(NativeHandleCapability.class);
            assertEquals(NativeSurfaceKind.WIN32_HWND, handles.nativeSurfaceKind());
            assertNotEquals(0, handles.nativeDisplayHandle());
            assertNotEquals(0, handles.nativeWindowHandle());
            var events = new ArrayList<HostKeyEvent>();
            window.setEventListener(new SurfaceEventListener() {
                @Override
                public void onKeyEvent(HostKeyEvent event) {
                    events.add(event);
                }
            });
            window.queryCapability(DropTargetCapability.class).setDropHandler(_ -> DropEffect.COPY);
            window.setSizeLimits(100, 100, 1200, 900);
            window.setEnabled(false);
            window.setEnabled(true);
            window.setResizable(false);
            window.setResizable(true);
            var cursor = window.queryCapability(CursorCapability.class);
            cursor.setCursor(new org.glavo.purefx.internal.glass.spi.tray.TrayIconImage(16, 16, new byte[1024]), 3, 4);
            cursor.setCursor(CursorShape.DEFAULT);
            assertTrue(window.clientX() >= 0);
            assertTrue(window.clientY() >= 0);
            var size = window.metrics().physicalSize();
            var presenter = window.queryCapability(SoftwarePresentCapability.class);
            try (var frame = presenter.acquireFrame(size.width(), size.height())) {
                assertNotNull(frame);
                frame.pixels().fill((byte) 0x77);
                frame.present(new IntRect(0, 0, size.width(), size.height()));
            }
            var child = host.createWindow(new WindowDescriptor("Child", new Size(180, 90), false, false));
            child.setOwner(handles.nativeWindowHandle());
            child.setFocusable(false);
            child.queryCapability(DropTargetCapability.class).setDropHandler(_ -> DropEffect.COPY);
            var childHandle = child.queryCapability(NativeHandleCapability.class);
            assertThrows(IllegalArgumentException.class, () -> window.setOwner(childHandle.nativeWindowHandle()));
            var steps = new ArrayList<Integer>();
            loop.post(() -> {
                steps.add(1);
                host.postMessage(handles.nativeWindowHandle(), 0x100, 13, 1);
                host.postMessage(handles.nativeWindowHandle(), 0x102, 'A', 1);
                loop.post(() -> steps.add(2));
                loop.runNestedLoop(() -> steps.size() < 2);
                steps.add(3);
                window.close();
                loop.post(() -> {
                    steps.add(4);
                    loop.requestExit();
                });
            });
            loop.scheduleAt(System.nanoTime() + 5_000_000_000L, loop::requestExit);
            loop.runLoop();
            assertEquals(List.of(), failures);
            assertEquals(List.of(1, 2, 3, 4), steps);
            assertEquals(KeyCode.ENTER.getCode(), events.getFirst().virtualKeyCode());
            assertTrue(events.stream().anyMatch(event -> "A".equals(event.text())));
            assertEquals(SurfaceLifecycleState.CLOSED, window.lifecycleState());
            assertEquals(SurfaceLifecycleState.CLOSED, child.lifecycleState());
            assertEquals(0, childHandle.nativeWindowHandle());
            assertEquals(0, childHandle.nativeDisplayHandle());
            child.close();
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void sharesUnboundDowncallHandlesAndDefersSpreadAdapters() {
        assumeTrue(WindowsABI.isSupported());
        assertTrue(Win32CallShim.currentThreadId() != 0);
        assertTrue(Win32CallShim.dpiForSystem() > 0);
        assertTrue(Win32CallShim.sameExactHandleForZeroArgIntCalls());
        assertTrue(Win32CallShim.killTimerExactHasNoSpreadAdapter());
    }
}
