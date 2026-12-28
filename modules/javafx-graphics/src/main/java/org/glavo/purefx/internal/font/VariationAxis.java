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

/// User-space range and naming metadata in fvar order.
@NotNullByDefault
public record VariationAxis(TableTag tag, float minValue, float defaultValue, float maxValue, int flags, int nameID) {
    /// Registered weight axis.
    public static final TableTag WGHT = TableTag.of("wght");

    /// Registered width axis.
    public static final TableTag WDTH = TableTag.of("wdth");

    /// Registered slant axis.
    public static final TableTag SLNT = TableTag.of("slnt");

    /// Registered italic axis.
    public static final TableTag ITAL = TableTag.of("ital");

    /// Registered optical size axis.
    public static final TableTag OPSZ = TableTag.of("opsz");

    /// Maps the asymmetric user range onto the normalized unit interval.
    float normalize(float value) {
        float x = Math.clamp(value, minValue, maxValue);
        if (x == defaultValue)
            return 0;
        return (x - defaultValue) / (x < defaultValue ? defaultValue - minValue : maxValue - defaultValue);
    }
}
