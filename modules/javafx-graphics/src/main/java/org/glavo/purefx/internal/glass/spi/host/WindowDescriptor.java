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

import org.glavo.purefx.internal.glass.base.geometry.Size;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Initial logical window size, host-managed frame preferences, and screen placement policy.
@SuppressWarnings("exports")
@NotNullByDefault
public record WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated,
        WindowInitialPlacement initialPlacement, boolean transparent) {
    /// Requires non-null descriptor components.
    public WindowDescriptor {
        Objects.requireNonNull(title);
        Objects.requireNonNull(initialLogicalSize);
        Objects.requireNonNull(initialPlacement);
    }

    public WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated,
            WindowInitialPlacement initialPlacement) {
        this(title, initialLogicalSize, resizable, decorated, initialPlacement, false);
    }

    /// Uses cursor-display centering by default for consistent desktop ergonomics across platforms.
    public WindowDescriptor(String title, Size initialLogicalSize, boolean resizable, boolean decorated) {
        this(title, initialLogicalSize, resizable, decorated, WindowInitialPlacement.CENTER_CURSOR_DISPLAY);
    }

    /// Returns a copy with the requested initial placement policy.
    public WindowDescriptor withInitialPlacement(WindowInitialPlacement placement) {
        return new WindowDescriptor(title, initialLogicalSize, resizable, decorated, placement, transparent);
    }
}
