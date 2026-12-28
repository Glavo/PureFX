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

/// Converts between AppKit and top-left desktop coordinates.
@NotNullByDefault
public record MacOSDisplayMapper(float primaryHeight) {
    /// The transform is its own inverse.
    public Rect flip(Rect r) {
        return new Rect(r.x(), primaryHeight - r.maxY(), r.width(), r.height());
    }

    /// Backing pixel rectangle for an AppKit frame.
    public IntRect physical(Rect frame, float scale) {
        var r = flip(frame);
        return new IntRect(Math.round(r.x() * scale), Math.round(r.y() * scale),
                Math.round(r.width() * scale), Math.round(r.height() * scale));
    }
}
