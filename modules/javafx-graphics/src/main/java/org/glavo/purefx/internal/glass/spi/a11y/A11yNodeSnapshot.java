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

package org.glavo.purefx.internal.glass.spi.a11y;

import org.glavo.purefx.internal.glass.base.geometry.Rect;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, redacted view of one accessible element.
@SuppressWarnings("exports")
@NotNullByDefault
public record A11yNodeSnapshot(long id, A11yRole role, String name, @Nullable String value,
                               Rect logicalBounds, int flags, @Unmodifiable List<Long> childIDs,
                               @Nullable Double valueMin, @Nullable Double valueMax, @Nullable Double valueNow) {
    /// Prevents disclosure even when a producer supplied sensitive text.
    public A11yNodeSnapshot {
        Objects.requireNonNull(role);
        Objects.requireNonNull(name);
        Objects.requireNonNull(logicalBounds);
        childIDs = List.copyOf(childIDs);
        if ((flags & (A11yFlag.PASSWORD.mask() | A11yFlag.SENSITIVE.mask())) != 0) value = null;
    }
}
