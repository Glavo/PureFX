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

package org.glavo.purefx.internal.geom;

import org.jetbrains.annotations.NotNullByDefault;

/// H.273 coding-independent code points, including unassigned byte values.
@SuppressWarnings("exports")
@NotNullByDefault
public record CICP(int colorPrimaries, int transferCharacteristics, int matrixCoefficients, boolean fullRange) {
    /// Full-range SRGB RGB.
    public static final CICP SRGB = new CICP(1, 13, 0, true);

    /// Full-range LINEAR SRGB RGB.
    public static final CICP LINEAR_SRGB = new CICP(1, 8, 0, true);

    /// Full-range DISPLAY P3 RGB.
    public static final CICP DISPLAY_P3 = new CICP(12, 13, 0, true);

    /// Full-range REC2020 RGB.
    public static final CICP REC2020 = new CICP(9, 14, 0, true);

    /// Full-range REC2100 PQ RGB.
    public static final CICP REC2100_PQ = new CICP(9, 16, 0, true);

    /// Full-range REC2100 HLG RGB.
    public static final CICP REC2100_HLG = new CICP(9, 18, 0, true);

    /// Requires unsigned byte code points.
    public CICP {
        if (((colorPrimaries | transferCharacteristics | matrixCoefficients) & ~255) != 0) {
            throw new IllegalArgumentException("CICP code point outside 0..255");
        }
    }
}
