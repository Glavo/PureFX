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

package test.org.glavo.purefx.font;

import org.glavo.purefx.internal.ffi.FontConfig;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Cross-platform unit tests for FontConfig style integer conversion.
@NotNullByDefault
class FontConfigMappingTest {
    @Test
    void weightStopsAndInterpolation() {
        assertEquals(100, FontConfig.mapWeight(-10));
        assertEquals(100, FontConfig.mapWeight(0));
        assertEquals(200, FontConfig.mapWeight(40));
        assertEquals(300, FontConfig.mapWeight(50));
        assertEquals(350, FontConfig.mapWeight(55));
        assertEquals(380, FontConfig.mapWeight(75));
        assertEquals(400, FontConfig.mapWeight(80));
        assertEquals(500, FontConfig.mapWeight(100));
        assertEquals(600, FontConfig.mapWeight(180));
        assertEquals(700, FontConfig.mapWeight(200));
        assertEquals(800, FontConfig.mapWeight(205));
        assertEquals(900, FontConfig.mapWeight(210));
        assertEquals(1000, FontConfig.mapWeight(215));
        assertEquals(1000, FontConfig.mapWeight(300));
        assertEquals(150, FontConfig.mapWeight(20));
        assertEquals(450, FontConfig.mapWeight(90));
        assertEquals(550, FontConfig.mapWeight(140));
    }

    @Test
    void widthBucketsAndBounds() {
        assertEquals(1, FontConfig.mapWidth(0));
        assertEquals(1, FontConfig.mapWidth(50));
        assertEquals(1, FontConfig.mapWidth(56));
        assertEquals(2, FontConfig.mapWidth(63));
        assertEquals(3, FontConfig.mapWidth(75));
        assertEquals(4, FontConfig.mapWidth(87));
        assertEquals(5, FontConfig.mapWidth(100));
        assertEquals(6, FontConfig.mapWidth(113));
        assertEquals(7, FontConfig.mapWidth(125));
        assertEquals(8, FontConfig.mapWidth(150));
        assertEquals(9, FontConfig.mapWidth(200));
        assertEquals(9, FontConfig.mapWidth(250));
    }

    @Test
    void slantAndSpacingFlags() {
        var roman = FontConfig.mapStyle(80, 100, 0, 0);
        assertEquals(400, roman.weightClass());
        assertEquals(5, roman.widthClass());
        assertFalse(roman.italic());
        assertFalse(roman.oblique());
        assertFalse(roman.monospace());

        var italic = FontConfig.mapStyle(200, 100, 100, 0);
        assertEquals(700, italic.weightClass());
        assertTrue(italic.italic());
        assertFalse(italic.oblique());
        assertFalse(italic.monospace());

        var obliqueMono = FontConfig.mapStyle(50, 75, 110, 100);
        assertEquals(300, obliqueMono.weightClass());
        assertEquals(3, obliqueMono.widthClass());
        assertFalse(obliqueMono.italic());
        assertTrue(obliqueMono.oblique());
        assertTrue(obliqueMono.monospace());
    }
}
