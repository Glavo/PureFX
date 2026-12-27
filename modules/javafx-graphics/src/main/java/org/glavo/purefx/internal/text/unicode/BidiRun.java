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

package org.glavo.purefx.internal.text.unicode;

import org.glavo.purefx.internal.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;

/// A contiguous logical UTF-16 range with a single resolved embedding level.
@SuppressWarnings("exports")
@NotNullByDefault
public record BidiRun(int start, int end, byte level) {
    /// Requires a non-empty range and a UAX #9 resolved level.
    public BidiRun {
        if (start < 0 || end <= start || level < 0 || level > 126) {
            throw new IllegalArgumentException("Invalid directional run");
        }
    }

    /// Direction in which logical positions advance on screen.
    public TextDirection direction() {
        return (level & 1) == 0 ? TextDirection.LTR : TextDirection.RTL;
    }
}
