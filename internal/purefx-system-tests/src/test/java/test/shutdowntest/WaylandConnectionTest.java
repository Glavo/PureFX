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

package test.shutdowntest;

import java.lang.foreign.MemorySegment;
import org.glavo.purefx.internal.glass.xdg.internal.XDGConnection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind.WAYLAND_SURFACE;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "purefx.xdg.backend", matches = "wayland")
class WaylandConnectionTest {
    @Test
    void protocolTablesSurviveGlassShutdownUntilRendererDisconnects() {
        MemorySegment surface;
        try (var renderer = XDGConnection.acquire(WAYLAND_SURFACE, true)) {
            try (var glass = XDGConnection.acquire(WAYLAND_SURFACE, false)) {
                assertEquals(renderer.nativeDisplayHandle(), glass.nativeDisplayHandle());
                surface = glass.waylandProtocol().address("wl_surface");
            }
            assertTrue(surface.scope().isAlive());
            assertSame(surface, renderer.waylandProtocol().address("wl_surface"));
        }
        assertFalse(surface.scope().isAlive());
    }
}
