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

package org.glavo.purefx.internal.glass.spi.host;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import java.util.Objects;

/// One monitor in top-left virtual desktop coordinates.
@NotNullByDefault
@SuppressWarnings("exports")
public record DisplayInfo(long displayID, String name, boolean primary, Rect logicalBounds, Rect logicalWorkArea,
        IntRect physicalBounds, float scaleFactor) {
    /// Requires positive dimensions and scale.
    public DisplayInfo {
        Objects.requireNonNull(name);
        if (logicalBounds.isEmpty() || logicalWorkArea.isEmpty() || physicalBounds.width() == 0
                || physicalBounds.height() == 0 || !Float.isFinite(scaleFactor) || scaleFactor <= 0)
            throw new IllegalArgumentException("Invalid display geometry");
    }

    /// Converts logical edges relative to this monitor's origin.
    public IntRect physical(Rect area) {
        int x = Math.round((area.x() - logicalBounds.x()) * scaleFactor);
        int y = Math.round((area.y() - logicalBounds.y()) * scaleFactor);
        return new IntRect(Math.addExact(physicalBounds.x(), x), Math.addExact(physicalBounds.y(), y),
                Math.round((area.maxX() - logicalBounds.x()) * scaleFactor) - x,
                Math.round((area.maxY() - logicalBounds.y()) * scaleFactor) - y);
    }

    /// Converts physical extents to logical units.
    public Rect logical(IntRect area) {
        return new Rect(logicalBounds.x() + (area.x() - physicalBounds.x()) / scaleFactor,
                logicalBounds.y() + (area.y() - physicalBounds.y()) / scaleFactor,
                area.width() / scaleFactor, area.height() / scaleFactor);
    }
}
