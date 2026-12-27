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

package org.glavo.purefx.internal.glass.spi.surface;

import org.glavo.purefx.internal.glass.base.geometry.Point;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Placement relative to the owner's logical coordinate system.
@SuppressWarnings("exports")
@NotNullByDefault
public record PopupAnchor(Rect anchorRectLogical, Point offsetLogical, PopupFlipRule flipRule) {
    /// Requires the owner rectangle, offset and flip policy.
    public PopupAnchor {
        Objects.requireNonNull(anchorRectLogical);
        Objects.requireNonNull(offsetLogical);
        Objects.requireNonNull(flipRule);
    }
}
