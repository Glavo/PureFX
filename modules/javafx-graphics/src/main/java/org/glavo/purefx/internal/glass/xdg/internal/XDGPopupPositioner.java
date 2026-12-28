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

package org.glavo.purefx.internal.glass.xdg.internal;

import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.spi.surface.PopupAnchor;
import org.glavo.purefx.internal.glass.spi.surface.PopupFlipRule;
import org.jetbrains.annotations.NotNullByDefault;

/// Popup placement relative to an owner or screen work area.
@NotNullByDefault
public final class XDGPopupPositioner {
    /// Static geometry only.
    private XDGPopupPositioner() {}

    /// Always permits sliding after any requested axis flips.
    public static int constraints(PopupFlipRule rule) {
        return 3 | switch (rule) {
            case NONE -> 0;
            case FLIP_HORIZONTAL -> 4;
            case FLIP_VERTICAL -> 8;
            case FLIP_BOTH -> 12;
        };
    }

    /// Anchors below the leading edge, preserving offsets on the opposite side.
    public static Rect position(PopupAnchor anchor, Size size, Size owner) {
        var box = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        int adjustments = constraints(anchor.flipRule());
        float w = Math.min(size.width(), owner.width());
        float h = Math.min(size.height(), owner.height());
        float maxX = owner.width() - w;
        float maxY = owner.height() - h;
        float x = box.x() + offset.x();
        float y = box.maxY() + offset.y();
        if (x > maxX && (adjustments & 4) != 0)
            x = box.maxX() - offset.x() - w;
        if (y > maxY && (adjustments & 8) != 0)
            y = box.y() - offset.y() - h;
        return new Rect(Math.clamp(x, 0, maxX), Math.clamp(y, 0, maxY), w, h);
    }
}
