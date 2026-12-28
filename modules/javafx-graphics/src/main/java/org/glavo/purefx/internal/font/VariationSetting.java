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

package org.glavo.purefx.internal.font;

import org.jetbrains.annotations.*;

/// A finite user-space coordinate for a registered or custom axis.
@NotNullByDefault
public record VariationSetting(TableTag tag, float value) {
    /// Rejects nonfinite coordinates.
    public VariationSetting {
        java.util.Objects.requireNonNull(tag);
        if (!Float.isFinite(value))
            throw new IllegalArgumentException("Invalid variation coordinate");
    }

    /// Typographic weight.
    public static VariationSetting weight(float value) {
        return new VariationSetting(VariationAxis.WGHT, value);
    }

    /// Width percentage.
    public static VariationSetting width(float value) {
        return new VariationSetting(VariationAxis.WDTH, value);
    }

    /// Slant angle.
    public static VariationSetting slant(float value) {
        return new VariationSetting(VariationAxis.SLNT, value);
    }

    /// Optical point size.
    public static VariationSetting opticalSize(float value) {
        return new VariationSetting(VariationAxis.OPSZ, value);
    }
}
