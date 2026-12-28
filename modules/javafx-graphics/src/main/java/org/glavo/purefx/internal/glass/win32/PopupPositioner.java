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

package org.glavo.purefx.internal.glass.win32;

import org.glavo.purefx.internal.glass.base.geometry.IntPoint;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.spi.surface.PopupAnchor;
import org.glavo.purefx.internal.glass.spi.surface.PopupFlipRule;
import org.jetbrains.annotations.NotNullByDefault;

/// Places an owned popup in the monitor's physical work area.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PopupPositioner {
    /// No instances.
    private PopupPositioner() {}

    /// Starts below the anchor at its left edge. Flipping preserves the gap on the opposite side.
    public static IntRect position(PopupAnchor anchor, Size logicalSize, float scaleFactor,
            IntPoint clientOrigin, IntRect workArea) {
        if (!Float.isFinite(scaleFactor) || scaleFactor <= 0) {
            throw new IllegalArgumentException("Expected a finite positive scale");
        }
        var box = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        int width = Math.min(workArea.width(), Math.round(logicalSize.width() * scaleFactor));
        int height = Math.min(workArea.height(), Math.round(logicalSize.height() * scaleFactor));
        long x = (long) clientOrigin.x() + Math.round((box.x() + offset.x()) * scaleFactor);
        long y = (long) clientOrigin.y() + Math.round((box.maxY() + offset.y()) * scaleFactor);
        var flip = anchor.flipRule();
        if (x + width > workArea.right()
                && (flip == PopupFlipRule.FLIP_HORIZONTAL || flip == PopupFlipRule.FLIP_BOTH)) {
            x = (long) clientOrigin.x() + Math.round((box.maxX() - offset.x()) * scaleFactor) - width;
        }
        if (y + height > workArea.bottom()
                && (flip == PopupFlipRule.FLIP_VERTICAL || flip == PopupFlipRule.FLIP_BOTH)) {
            y = (long) clientOrigin.y() + Math.round((box.y() - offset.y()) * scaleFactor) - height;
        }
        return new IntRect(Math.clamp(x, workArea.x(), workArea.right() - width),
                Math.clamp(y, workArea.y(), workArea.bottom() - height), width, height);
    }
}
