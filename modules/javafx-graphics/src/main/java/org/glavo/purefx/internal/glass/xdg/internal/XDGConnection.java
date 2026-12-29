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

package org.glavo.purefx.internal.glass.xdg.internal;

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;
import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandProtocolDefs;
import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandSharedMemory;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind.*;

/// Prism can start before Glass. One host and one renderer may share a display,
/// which stays connected until both have released their leases.
public final class XDGConnection implements NativeHandleCapability, AutoCloseable {
    private static final List<Display> displays = new ArrayList<>();

    private static final class Display {
        final Arena arena = Arena.ofShared();
        final NativeSurfaceKind kind;
        final XDGCall api;
        final MemorySegment pointer;
        final int screen;
        final WaylandProtocolDefs protocol;
        boolean glass, renderer;

        Display(NativeSurfaceKind kind) {
            this.kind = kind;
            try {
                if (kind == WAYLAND_SURFACE) {
                    // Queued events still reference wl_message signatures during wl_display_disconnect,
                    // even when Glass has destroyed its proxies and only the renderer remains.
                    protocol = new WaylandProtocolDefs(arena);
                    api = XDGCall.loadAny(arena, List.of("libwayland-client.so.0", "libwayland-client.so"),
                            Map.of("wl_display_connect", "pp", "wl_display_disconnect", "vp"));
                    WaylandSharedMemory.probe();
                    pointer = api.p("wl_display_connect", NULL);
                    if (pointer.address() == 0)
                        throw new IllegalStateException("Cannot connect to Wayland");
                    screen = 0;
                } else if (kind == XCB_WINDOW) {
                    protocol = null;
                    api = XDGCall.loadAny(arena, List.of("libxcb.so.1", "libxcb.so"),
                            Map.of("xcb_connect", "ppp", "xcb_disconnect", "vp", "xcb_connection_has_error", "ip"));
                    var index = arena.allocate(JAVA_INT);
                    pointer = api.p("xcb_connect", NULL, index);
                    if (pointer.address() == 0)
                        throw new IllegalStateException("Cannot connect to DISPLAY");
                    try {
                        if (api.i("xcb_connection_has_error", pointer) != 0)
                            throw new IllegalStateException("Cannot connect to DISPLAY");
                        screen = index.get(JAVA_INT, 0);
                    } catch (Throwable ex) {
                        api.v("xcb_disconnect", pointer);
                        throw ex;
                    }
                } else
                    throw new IllegalArgumentException("Unknown display family " + kind);
            } catch (Throwable ex) {
                arena.close();
                throw ex;
            }
        }

        void disconnect() {
            try (arena) {
                api.v(kind == WAYLAND_SURFACE ? "wl_display_disconnect" : "xcb_disconnect", pointer);
            }
        }
    }

    private final Display display;
    private final boolean renderer;
    private boolean closed;

    private XDGConnection(Display display, boolean renderer) {
        this.display = display;
        this.renderer = renderer;
        if (renderer)
            display.renderer = true;
        else
            display.glass = true;
    }

    public static synchronized XDGConnection acquire(NativeSurfaceKind kind, boolean renderer) {
        for (Display display : displays) {
            if (kind == display.kind && !(renderer ? display.renderer : display.glass)) {
                return new XDGConnection(display, renderer);
            }
        }
        var display = new Display(kind);
        displays.add(display);
        return new XDGConnection(display, renderer);
    }

    public MemorySegment pointer() {
        return display.pointer;
    }

    public WaylandProtocolDefs waylandProtocol() {
        if (display.protocol == null)
            throw new IllegalStateException("Not a Wayland display");
        return display.protocol;
    }

    public int screen() {
        return display.screen;
    }

    @Override
    public long nativeHandle() {
        return 0;
    }

    @Override
    public long nativeDisplayHandle() {
        return display.pointer.address();
    }

    @Override
    public NativeSurfaceKind nativeSurfaceKind() {
        return display.kind;
    }

    @Override
    public void close() {
        synchronized (XDGConnection.class) {
            if (closed)
                return;
            closed = true;
            if (renderer)
                display.renderer = false;
            else
                display.glass = false;
            if (display.glass || display.renderer)
                return;
            displays.remove(display);
        }
        display.disconnect();
    }
}
