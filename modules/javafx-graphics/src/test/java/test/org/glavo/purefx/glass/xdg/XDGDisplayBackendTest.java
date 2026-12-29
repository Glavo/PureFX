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

package test.org.glavo.purefx.glass.xdg;

import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandSharedMemory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.Map;

import static org.glavo.purefx.internal.glass.xdg.XDGDisplayBackend.*;
import static org.junit.jupiter.api.Assertions.*;

class XDGDisplayBackendTest {
    private static final Map<String, String> BOTH = Map.of("DISPLAY", ":1", "WAYLAND_DISPLAY", "wayland-0");

    @Test
    void autoUsesDisplayEndpointsRegardlessOfSessionType() {
        assertEquals(WAYLAND, AUTO.connect(Map.of("WAYLAND_SOCKET", "3"), () -> WAYLAND, () -> fail()));
        assertEquals(WAYLAND, AUTO.connect(BOTH, () -> WAYLAND, () -> fail()));
        var forwarded = Map.of("DISPLAY", "localhost:10.0", "XDG_SESSION_TYPE", "wayland", "WAYLAND_SOCKET", " ");
        assertEquals(X11, AUTO.connect(forwarded, () -> fail(), () -> X11));
        var missing = Map.of("XDG_SESSION_TYPE", "x11", "DISPLAY", " ");
        assertFalse(hasDisplay(missing));
        assertThrows(UnsupportedOperationException.class, () -> AUTO.connect(missing, () -> fail(), () -> fail()));
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    void sharedMemoryProbeNeedsNoCompositor() {
        WaylandSharedMemory.probe();
    }

    @Test
    void autoFallsBackOnlyWhenX11IsAdvertised() {
        var first = new UnsatisfiedLinkError();
        assertEquals(X11, AUTO.connect(BOTH, () -> { throw first; }, () -> X11));
        assertSame(first, assertThrows(UnsatisfiedLinkError.class, () ->
                AUTO.connect(Map.of("WAYLAND_SOCKET", "3"), () -> { throw first; }, () -> fail())));
        var second = new IllegalStateException();
        assertSame(second, assertThrows(IllegalStateException.class, () ->
                AUTO.connect(BOTH, () -> { throw first; }, () -> { throw second; })));
        assertArrayEquals(new Throwable[] { first }, second.getSuppressed());
    }

    @Test
    void explicitProtocolsNeverFallBack() {
        assertThrows(IllegalStateException.class, () ->
                WAYLAND.connect(BOTH, () -> { throw new IllegalStateException(); }, () -> fail()));
        assertThrows(IllegalStateException.class, () ->
                X11.connect(BOTH, () -> fail(), () -> { throw new IllegalStateException(); }));
    }
}
