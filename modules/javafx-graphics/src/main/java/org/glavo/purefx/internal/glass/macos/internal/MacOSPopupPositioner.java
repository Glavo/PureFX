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
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.surface.*;

/// Converts flipped owner coordinates into AppKit screen points.
@NotNullByDefault
public final class MacOSPopupPositioner {
    /// Static geometry only.
    private MacOSPopupPositioner() {}

    /// Flips around the anchor before clamping to the screen work area.
    public static Rect position(PopupAnchor anchor, Size size, Rect owner, Rect screen) {
        var a = anchor.anchorRectLogical();
        var d = anchor.offsetLogical();
        var rule = anchor.flipRule();
        float w = Math.min(size.width(), screen.width()), h = Math.min(size.height(), screen.height());
        float x = owner.x() + a.x() + d.x(), y = owner.maxY() - a.maxY() - d.y() - h;
        if (x + w > screen.maxX() && (rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_HORIZONTAL))
            x = owner.x() + a.maxX() - d.x() - w;
        if (y < screen.y() && (rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_VERTICAL))
            y = owner.maxY() - a.y() + d.y();
        return new Rect(Math.clamp(x, screen.x(), screen.maxX() - w),
                Math.clamp(y, screen.y(), screen.maxY() - h), w, h);
    }
}
