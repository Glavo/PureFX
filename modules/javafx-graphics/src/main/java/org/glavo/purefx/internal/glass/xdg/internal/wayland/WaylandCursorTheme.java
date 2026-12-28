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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.glavo.purefx.internal.glass.spi.surface.CursorShape;
import org.glavo.purefx.internal.glass.xdg.internal.XDGCall;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Fallback for compositors without the cursor-shape protocol.
@SuppressWarnings("restricted")
final class WaylandCursorTheme implements AutoCloseable {
    private final WaylandHost host;
    private final Arena arena = Arena.ofConfined();
    private final XDGCall cursors;
    private final MemorySegment theme, surface;

    WaylandCursorTheme(WaylandHost host) {
        this.host = host;
        try {
            cursors = XDGCall.loadAny(arena, List.of("libwayland-cursor.so.0", "libwayland-cursor.so"),
                    Map.of("wl_cursor_theme_load", "ppip", "wl_cursor_theme_destroy", "vp",
                            "wl_cursor_theme_get_cursor", "ppp", "wl_cursor_image_get_buffer", "pp"));
            theme = cursors.p("wl_cursor_theme_load", NULL, 24, host.global("wl_shm"));
            if (theme.equals(NULL))
                throw new UnsupportedOperationException("Missing cursor theme");
            try {
                surface = host.create(host.global("wl_compositor"), 0, "wl_surface");
            } catch (Throwable failure) {
                cursors.v("wl_cursor_theme_destroy", theme);
                throw failure;
            }
        } catch (Throwable failure) {
            arena.close();
            throw failure;
        }
    }

    void apply(MemorySegment pointer, int serial, CursorShape shape) {
        String name = switch (shape) {
            case TEXT -> "xterm";
            case POINTER -> "hand2";
            case WAIT, PROGRESS -> "watch";
            case GRAB, GRABBING, MOVE -> "fleur";
            case RESIZE_EW -> "sb_h_double_arrow";
            case RESIZE_NS -> "sb_v_double_arrow";
            case RESIZE_NESW -> "top_right_corner";
            case RESIZE_NWSE -> "top_left_corner";
            case CROSSHAIR -> "crosshair";
            case NOT_ALLOWED -> "not-allowed";
            default -> "left_ptr";
        };
        try (var scratch = Arena.ofConfined()) {
            var cursor = cursors.p("wl_cursor_theme_get_cursor", theme, scratch.allocateFrom(name));
            if (cursor.equals(NULL))
                cursor = cursors.p("wl_cursor_theme_get_cursor", theme, scratch.allocateFrom("left_ptr"));
            if (cursor.equals(NULL) || cursor.reinterpret(16).get(JAVA_INT, 0) == 0)
                return;
            var images = cursor.reinterpret(16).get(ADDRESS, 8);
            var image = images.reinterpret(8).get(ADDRESS, 0).reinterpret(20);
            var buffer = cursors.p("wl_cursor_image_get_buffer", image);
            if (buffer.equals(NULL))
                return;
            host.request(pointer, 0, serial, surface, image.get(JAVA_INT, 8), image.get(JAVA_INT, 12));
            host.request(surface, 1, buffer, 0, 0);
            host.request(surface, 2, 0, 0, image.get(JAVA_INT, 0), image.get(JAVA_INT, 4));
            host.request(surface, 6);
        }
    }

    @Override
    public void close() {
        try (arena) {
            host.destroy(surface, 0);
            cursors.v("wl_cursor_theme_destroy", theme);
        }
    }
}
