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

import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandPointerGrab;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WaylandPointerGrabTest {
    private final WaylandPointerGrab<Object> grab = new WaylandPointerGrab<>();
    private final Object window = new Object();

    @Test
    void transfersOnlyTheOriginatingDragAndCancelsOnLeave() {
        grab.press(window, 1, 42);
        assertFalse(grab.beginMove(window));
        grab.motion(window);
        assertFalse(grab.beginMove(new Object()));
        assertTrue(grab.beginMove(window));
        assertEquals(42, grab.serial());
        assertNull(grab.origin());
        assertFalse(grab.beginMove(window));
        assertTrue(grab.leave());
        assertEquals(0, grab.buttons());
        assertFalse(grab.leave());
    }

    @Test
    void ignoresSecondaryButtonsAndExpiredPresses() {
        grab.press(window, 2, 1);
        grab.motion(window);
        assertFalse(grab.beginMove(window));
        grab.release(2);
        grab.press(window, 1, 2);
        grab.motion(window);
        grab.release(1);
        assertFalse(grab.beginMove(window));
        assertFalse(grab.leave());
    }

    @Test
    void ordinaryDragKeepsItsDataSourceOnLeave() {
        grab.press(window, 1, 3);
        grab.motion(window);
        assertFalse(grab.leave());
        assertSame(window, grab.origin());
        assertFalse(grab.beginMove(window));
        grab.reset();
        assertNull(grab.origin());
    }
}
