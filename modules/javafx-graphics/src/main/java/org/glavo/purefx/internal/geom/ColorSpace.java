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

/// RGB encoding and dynamic range.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ColorSpace {
    /// Standard sRGB.
    SRGB(CICP.SRGB),

    /// Linear light with sRGB primaries.
    LINEAR_SRGB(CICP.LINEAR_SRGB),

    /// P3 primaries with the sRGB transfer curve.
    DISPLAY_P3(CICP.DISPLAY_P3),

    /// BT.2020 SDR.
    REC2020(CICP.REC2020),

    /// Extended-range linear sRGB (scRGB).
    EXTENDED_LINEAR_SRGB(CICP.LINEAR_SRGB),

    /// BT.2100 perceptual quantizer.
    REC2100_PQ(CICP.REC2100_PQ),

    /// BT.2100 hybrid log-gamma.
    REC2100_HLG(CICP.REC2100_HLG);

    /// Full-range RGB metadata.
    private final CICP cicp;

    /// Associates the encoding with its code points.
    ColorSpace(CICP cicp) {
        this.cicp = cicp;
    }

    /// Returns the corresponding CICP tuple.
    public CICP cicp() {
        return cicp;
    }

    /// Reports a linear-light encoding.
    public boolean isLinear() {
        return cicp.transferCharacteristics() == 8;
    }

    /// Reports a gamut extending beyond standard sRGB.
    public boolean isWideGamut() {
        return this != SRGB && this != LINEAR_SRGB;
    }

    /// Reports support for extended luminance.
    public boolean isHDR() {
        return this == EXTENDED_LINEAR_SRGB || this == REC2100_PQ || this == REC2100_HLG;
    }
}
