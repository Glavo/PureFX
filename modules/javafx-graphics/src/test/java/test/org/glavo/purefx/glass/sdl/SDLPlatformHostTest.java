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

package test.org.glavo.purefx.glass.sdl;

import com.sun.glass.events.KeyEvent;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.sdl.SDLPlatformHost;
import org.glavo.purefx.internal.glass.spi.clipboard.ClipboardCapability;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.lang.foreign.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "PUREFX_TEST_SDL", matches = "1")
class SDLPlatformHostTest {
    @Test
    void windowFrameAndPopupLifecycle() {
        assertEquals("dummy", System.getenv("SDL_VIDEO_DRIVER"));
        try (var host = new SDLPlatformHost()) {
            assertFalse(host.displays().isEmpty());
            var window = host.createWindow(new WindowDescriptor("Main", new Size(80, 60), true, true));
            var placement = window.queryCapability(WindowPlacementCapability.class);
            placement.setScreenBounds(new Rect(30, 35, 120, 90));
            window.setVisible(true);
            assertEquals(new IntSize(120, 90), window.metrics().physicalSize());
            var display = window.queryCapability(SoftwarePresentCapability.class);
            assertNull(display.acquireFrame(80, 60));
            try (var frame = display.acquireFrame(120, 90)) {
                frame.pixels().fill((byte) 0xff);
                frame.present(new IntRect(0, 0, 120, 90));
                assertThrows(IllegalStateException.class, () -> frame.present());
            }
            var anchor = new PopupAnchor(new Rect(8, 4, 1, 2), new Point(0, 0), PopupFlipRule.NONE);
            var popup = window.createPopup(anchor, new Size(25, 20));
            assertEquals(SurfaceLifecycleState.ACTIVE, popup.lifecycleState());
            popup.reposition(anchor, new Size(32, 20));
            assertEquals(new IntSize(32, 20), popup.metrics().physicalSize());
            window.close();
            assertEquals(SurfaceLifecycleState.CLOSED, popup.lifecycleState());
            assertEquals(SurfaceLifecycleState.CLOSED, window.lifecycleState());
        }
    }

    @Test
    void idleLoopWakesForPostedWorkAndNestedTimers() throws InterruptedException {
        try (var host = new SDLPlatformHost()) {
            var loop = host.eventLoop();
            var events = new ArrayList<String>();
            var waiting = new AtomicBoolean(true);
            loop.scheduleAt(host.nanoTime() + 3_000_000_000L, () -> {
                events.add("timeout");
                loop.requestExit();
            });
            Thread worker = Thread.startVirtualThread(() -> loop.post(() -> {
                events.add("posted");
                loop.scheduleAt(host.nanoTime() + 1_000_000, () -> waiting.set(false));
                loop.runNestedLoop(waiting::get);
                events.add("resumed");
                loop.requestExit();
            }));
            loop.runLoop();
            worker.join();
            assertEquals(List.of("posted", "resumed"), events);
            assertFalse(waiting.get());
        }
    }

    @Test
    @SuppressWarnings("restricted")
    void nativeEventsRouteToTheirWindow() throws Throwable {
        try (var host = new SDLPlatformHost(); var arena = Arena.ofConfined()) {
            var first = host.createWindow(new WindowDescriptor("First", new Size(60, 60), true, true));
            var second = host.createWindow(new WindowDescriptor("Second", new Size(60, 60), true, true));
            var keys = new ArrayList<HostKeyEvent>();
            var buttons = new ArrayList<HostPointerEvent>();
            var closed = new AtomicBoolean();
            var loop = host.eventLoop();
            second.setEventListener(new SurfaceEventListener() {
                @Override
                public void onPointerEvent(HostPointerEvent event) {
                    buttons.add(event);
                }

                @Override
                public void onKeyEvent(HostKeyEvent event) {
                    keys.add(event);
                }

                @Override
                public void onCloseRequested() {
                    closed.set(true);
                    loop.requestExit();
                }
            });
            String name = System.getProperty("os.name").startsWith("Windows") ? "SDL3.dll"
                    : System.getProperty("os.name").startsWith("Mac") ? "libSDL3.0.dylib" : "libSDL3.so.0";
            var symbols = SymbolLookup.libraryLookup(name, arena);
            var push = Linker.nativeLinker().downcallHandle(symbols.find("SDL_PushEvent").orElseThrow(),
                    FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
            var event = arena.allocate(128, 8);
            event.set(JAVA_INT, 0, 0x401);
            event.set(JAVA_INT, 16, (int) first.surfaceID());
            event.set(JAVA_BYTE, 24, (byte) 3);
            assertEquals(1, (byte) push.invokeExact(event));
            event.set(JAVA_INT, 16, (int) second.surfaceID());
            assertEquals(1, (byte) push.invokeExact(event));
            event.set(JAVA_INT, 0, 0x300);
            event.set(JAVA_INT, 24, 4);
            event.set(JAVA_INT, 28, 'a');
            event.set(JAVA_SHORT, 32, (short) 0x40);
            assertEquals(1, (byte) push.invokeExact(event));
            event.set(JAVA_INT, 0, 0x303);
            event.set(ADDRESS, 24, arena.allocateFrom("\u03bb"));
            assertEquals(1, (byte) push.invokeExact(event));
            event.set(JAVA_INT, 0, 0x210);
            assertEquals(1, (byte) push.invokeExact(event));
            loop.scheduleAt(host.nanoTime() + 3_000_000_000L, loop::requestExit);
            loop.runLoop();
            assertTrue(closed.get());
            assertEquals(1, buttons.size());
            assertEquals(2, buttons.getFirst().button());
            assertEquals(2, buttons.getFirst().buttonsMask());
            assertEquals(2, keys.size());
            assertEquals(KeyEvent.VK_A, keys.getFirst().virtualKeyCode());
            assertEquals(2, keys.getFirst().modifiersMask());
            assertEquals("\u03bb", keys.getLast().text());
        }
    }

    @Test
    void clipboardRoundTripsUTF8() {
        assertEquals("dummy", System.getenv("SDL_VIDEO_DRIVER"));
        try (var host = new SDLPlatformHost()) {
            var clipboard = host.queryCapability(ClipboardCapability.class);
            clipboard.write(DataTransfer.builder().putText("SDL \u03bb").build());
            assertTrue(clipboard.hasFormat(DataTransfer.TEXT_PLAIN));
            assertEquals("SDL \u03bb", clipboard.readAsync().join().getText());
            clipboard.write(DataTransfer.builder().putHTML("<b>local</b>").build());
            assertEquals("<b>local</b>", clipboard.readAsync().join().getHTML());
        }
    }
}
