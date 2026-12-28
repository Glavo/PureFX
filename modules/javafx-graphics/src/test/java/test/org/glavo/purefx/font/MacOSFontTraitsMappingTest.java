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

import org.glavo.purefx.internal.glass.macos.internal.MacOSFontDiscovery;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;

/// Cross-platform unit tests for CoreText style mapping plus macOS live discovery smoke check.
@NotNullByDefault
class MacOSFontTraitsMappingTest {
    @Test
    void mapsSymbolicAndContinuousTraits() {
        var regular = MacOSFontDiscovery.mapCoreTextStyle(0, 0.0, 0.0, 0.0);
        assertEquals(400, regular.weightClass());
        assertEquals(5, regular.widthClass());
        assertFalse(regular.italic());
        assertFalse(regular.oblique());
        assertFalse(regular.monospace());

        var boldItalicMono = MacOSFontDiscovery.mapCoreTextStyle((1 << 0) | (1 << 1) | (1 << 10), 0.4, 0.2, 0.0);
        assertEquals(700, boldItalicMono.weightClass());
        assertTrue(boldItalicMono.italic());
        assertFalse(boldItalicMono.oblique());
        assertTrue(boldItalicMono.monospace());

        var obliqueCondensed = MacOSFontDiscovery.mapCoreTextStyle(1 << 6, -0.4, 0.15, 0.0);
        assertEquals(300, obliqueCondensed.weightClass());
        assertEquals(3, obliqueCondensed.widthClass());
        assertFalse(obliqueCondensed.italic());
        assertTrue(obliqueCondensed.oblique());

        var unknownWeight = MacOSFontDiscovery.mapCoreTextStyle(1 << 1 | (1 << 5), Double.NaN, Double.NaN, Double.NaN);
        assertEquals(700, unknownWeight.weightClass());
        assertEquals(7, unknownWeight.widthClass());
        assertFalse(unknownWeight.oblique());
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void discoversSystemFontsWithoutAppKit() {
        var result = MacOSFontDiscovery.discover();
        assertNotNull(result);
        assertFalse(result.faces().isEmpty());
        assertTrue(result.aliases().containsKey("system"));
    }
}
