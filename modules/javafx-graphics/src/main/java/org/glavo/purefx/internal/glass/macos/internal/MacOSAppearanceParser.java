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
import org.glavo.purefx.internal.glass.spi.host.*;

/// Combines appearance names with independent accessibility preferences.
@NotNullByDefault
public final class MacOSAppearanceParser {
    /// Static mapping only.
    private MacOSAppearanceParser() {}

    /// Includes the vibrant and high-contrast Aqua variants.
    public static SystemAppearance parse(String name, boolean contrast, boolean reduced, @Nullable Integer accent) {
        return new SystemAppearance(name.contains("Dark") ? ColorScheme.DARK : ColorScheme.LIGHT,
                contrast || name.contains("HighContrast"), reduced, accent);
    }

    public static int argb(double red, double green, double blue) {
        return 0xff000000 | channel(red) << 16 | channel(green) << 8 | channel(blue);
    }

    private static int channel(double value) {
        return (int) Math.round(255 * Math.clamp(value, 0, 1));
    }
}
