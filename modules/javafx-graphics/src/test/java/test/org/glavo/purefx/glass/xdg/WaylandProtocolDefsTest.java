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

import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandProtocolDefs;
import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandScrollFrame;
import org.glavo.purefx.internal.glass.spi.surface.HostScrollPhase;
import org.glavo.purefx.internal.glass.spi.surface.HostScrollSource;
import org.glavo.purefx.internal.glass.xdg.internal.XDGPopupPositioner;
import org.glavo.purefx.internal.glass.spi.surface.PopupFlipRule;
import java.lang.foreign.*;
import java.util.HashSet;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

/// Validates native descriptors without loading a Wayland client library.
@SuppressWarnings("restricted")
@NotNullByDefault
final class WaylandProtocolDefsTest {
    /// A pointer frame combines axes and can carry a lift without any distance.
    @Test
    void scrollFrames() {
        var frame = new WaylandScrollFrame();
        frame.axis(0, 3);
        frame.source(1);
        frame.axis(1, -1);
        frame.axis(0, 0.5f);
        var sample = java.util.Objects.requireNonNull(frame.finish(10, 20, 0, 0));
        assertEquals(-1, sample.scrollDeltaX());
        assertEquals(3.5f, sample.scrollDeltaY());
        assertEquals(HostScrollSource.TRACKPAD, sample.scrollSource());
        assertTrue(sample.preciseScroll());
        assertEquals(HostScrollPhase.CHANGED, sample.scrollPhase());
        assertNull(frame.finish(10, 20, 0, 0));
        frame.stop();
        var end = java.util.Objects.requireNonNull(frame.finish(10, 20, 0, 0));
        assertEquals(0, end.scrollDeltaY());
        assertEquals(HostScrollPhase.ENDED, end.scrollPhase());
        assertEquals(HostScrollSource.UNKNOWN, end.scrollSource());
        frame.source(3);
        frame.axis(1, 1);
        var wheel = java.util.Objects.requireNonNull(frame.finish(10, 20, 0, 0));
        assertEquals(HostScrollSource.WHEEL, wheel.scrollSource());
        assertEquals(HostScrollPhase.NONE, wheel.scrollPhase());
        assertFalse(wheel.preciseScroll());
    }

    /// Follows a borrowed C string.
    private static String string(MemorySegment table, int offset) {
        var ptr = table.get(ADDRESS, offset);
        assertNotEquals(0, ptr.address());
        return ptr.reinterpret(256).getString(0);
    }

    /// Checks all interfaces and cross-references in LP64 layout.
    @Test
    void tables() {
        org.junit.jupiter.api.Assumptions.assumeTrue(ADDRESS.byteSize() == 8);
        try (var arena = Arena.ofConfined()) {
            var defs = new WaylandProtocolDefs(arena);
            assertEquals(3, defs.address("xdg_activation_v1").get(JAVA_INT, 12));
            var input = defs.address("zwp_text_input_v3");
            var manager = defs.address("ext_background_effect_manager_v1");
            assertEquals(2, manager.get(JAVA_INT, 12));
            assertEquals(1, manager.get(JAVA_INT, 24));
            assertEquals(2, defs.address("ext_background_effect_surface_v1").get(JAVA_INT, 12));
            assertEquals(8, input.get(JAVA_INT, 12));
            assertEquals(6, input.get(JAVA_INT, 24));
            assertEquals(2, defs.address("zwp_text_input_manager_v3").get(JAVA_INT, 12));
            var addresses = new HashSet<Long>();
            for (var name : defs.names())
                assertTrue(addresses.add(defs.address(name).address()));
            for (var name : defs.names()) {
                var iface = defs.address(name);
                assertEquals(40, iface.byteSize());
                assertEquals(name, string(iface, 0));
                assertTrue(iface.get(JAVA_INT, 8) > 0);
                for (int offset : new int[] { 16, 32 }) {
                    int count = iface.get(JAVA_INT, offset == 16 ? 12 : 24);
                    var ptr = iface.get(ADDRESS, offset);
                    assertEquals(count == 0, ptr.address() == 0);
                    if (count == 0)
                        continue;
                    var table = ptr.reinterpret(count * 24L);
                    for (int i = 0; i < count; i++) {
                        var message = table.asSlice(i * 24L, 24);
                        assertFalse(string(message, 0).isBlank());
                        String sig = string(message, 8).replaceAll("[0-9?]", "");
                        var types = message.get(ADDRESS, 16).reinterpret(sig.length() * 8L);
                        for (int j = 0; j < sig.length(); j++) {
                            long type = types.getAtIndex(ADDRESS, j).address();
                            if (type != 0) {
                                assertTrue(addresses.contains(type));
                                assertTrue("on".indexOf(sig.charAt(j)) >= 0);
                            }
                        }
                    }
                }
            }
            var iconManager = defs.address("xdg_toplevel_icon_manager_v1");
            var setIcon = iconManager.get(ADDRESS, 16).reinterpret(72).asSlice(48, 24);
            assertEquals("set_icon", string(setIcon, 0));
            assertEquals("o?o", string(setIcon, 8));
            var icon = defs.address("xdg_toplevel_icon_v1");
            var addBuffer = icon.get(ADDRESS, 16).reinterpret(72).asSlice(48, 24);
            assertEquals("add_buffer", string(addBuffer, 0));
            assertEquals("oi", string(addBuffer, 8));
            assertEquals(defs.address("wl_buffer").address(),
                    addBuffer.get(ADDRESS, 16).reinterpret(8).get(ADDRESS, 0).address());

            var xdg = defs.address("xdg_surface");
            assertEquals(5, xdg.get(JAVA_INT, 12));
            assertEquals(1, xdg.get(JAVA_INT, 24));
            var popup = xdg.get(ADDRESS, 16).reinterpret(120).asSlice(48, 24);
            assertEquals("get_popup", string(popup, 0));
            assertEquals("n?oo", string(popup, 8));
            var types = popup.get(ADDRESS, 16).reinterpret(24);
            assertEquals(defs.address("xdg_popup").address(), types.get(ADDRESS, 0).address());
            assertEquals(xdg.address(), types.get(ADDRESS, 8).address());
            assertEquals(defs.address("xdg_positioner").address(), types.get(ADDRESS, 16).address());
            assertEquals("nhi", string(defs.address("wl_shm").get(ADDRESS, 16).reinterpret(24), 8));
            assertEquals("uhu", string(defs.address("wl_keyboard").get(ADDRESS, 32).reinterpret(24), 8));
        }
    }

    /// Constraint flags use the wire bit assignments.
    @Test
    void adjustments() {
        assertEquals(3, XDGPopupPositioner.constraints(PopupFlipRule.NONE));
        assertEquals(7, XDGPopupPositioner.constraints(PopupFlipRule.FLIP_HORIZONTAL));
        assertEquals(11, XDGPopupPositioner.constraints(PopupFlipRule.FLIP_VERTICAL));
        assertEquals(15, XDGPopupPositioner.constraints(PopupFlipRule.FLIP_BOTH));
    }
}
