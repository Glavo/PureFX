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

package org.glavo.purefx.internal.glass;

import com.sun.prism.impl.PrismSettings;

/// Overrides desktop scaling for embedded toolkits and explicit Glass configurations.
public final class DesktopScale {
    private DesktopScale() {}

    public static float override(String property) {
        if (!PrismSettings.allowHiDPIScaling)
            return 1;
        String value = System.getProperty(property, "").strip().toLowerCase(java.util.Locale.ROOT);
        if (value.isEmpty())
            return 0;
        try {
            float scale;
            if (value.endsWith("%"))
                scale = Float.parseFloat(value.substring(0, value.length() - 1)) / 100;
            else if (value.endsWith("dpi"))
                scale = Float.parseFloat(value.substring(0, value.length() - 3)) / 96;
            else
                scale = Float.parseFloat(value);
            return scale > 0 && Float.isFinite(scale) ? scale : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
}
