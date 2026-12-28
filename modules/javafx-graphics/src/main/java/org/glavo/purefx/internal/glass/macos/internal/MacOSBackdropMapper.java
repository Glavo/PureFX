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

package org.glavo.purefx.internal.glass.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.surface.WindowBackdrop;

/// Visual effect materials used when native glass is unavailable.
@NotNullByDefault
public final class MacOSBackdropMapper {
    /// Static mapping.
    private MacOSBackdropMapper() {}

    /// First release with semantic background materials.
    private static final MacOSVersion MODERN = new MacOSVersion(10, 14, 0);

    /// Clearing the backdrop never requires an effect view.
    public static boolean isBackdropSupported(WindowBackdrop value, MacOSVersion version) {
        return value == WindowBackdrop.NONE || version.isAtLeast(10, 10);
    }

    /// Maps to NSVisualEffectMaterial.
    public static long material(WindowBackdrop value) {
        return material(value, MODERN);
    }

    /// Selects classic materials on Yosemite through High Sierra.
    public static long material(WindowBackdrop value, MacOSVersion version) {
        if (!version.isAtLeast(10, 10))
            return 0;
        boolean modern = version.isAtLeast(10, 14);
        return switch (value) {
            case MICA -> modern ? 12 : 1;
            case MICA_ALT -> modern ? 21 : 3;
            case LIQUID_GLASS, ACRYLIC -> modern ? 13 : 2;
            case NONE -> 0;
        };
    }
}
