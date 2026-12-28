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

import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandScale;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WaylandScaleTest {
    @Test
    void explicitScaleOnlyRequiresViewporter() {
        for (boolean manager : new boolean[] { false, true }) {
            var scale = new WaylandScale(true, manager, true, 1.75f);
            assertTrue(scale.useViewport());
            assertFalse(scale.subscribe());
            assertEquals(1.75f, scale.resolve(1));
            assertEquals(1.75f, scale.resolve(2));
        }
    }

    @Test
    void tracksCompositorPreferencesWithoutAnOverride() {
        var scale = new WaylandScale(true, true, true, 0);
        assertTrue(scale.useViewport());
        assertTrue(scale.subscribe());
        assertEquals(1.25f, scale.resolve(1.25f));
        assertEquals(2, scale.resolve(2));
    }

    @Test
    void fallsBackToIntegerBufferScaleWithoutViewporter() {
        var scale = new WaylandScale(false, true, true, 1.75f);
        assertFalse(scale.useViewport());
        assertFalse(scale.subscribe());
        assertEquals(2, scale.resolve(1));
        assertEquals(1, new WaylandScale(false, false, false, 1.75f).resolve(1));
        assertEquals(2, new WaylandScale(true, false, true, 0).resolve(2));
    }
}
