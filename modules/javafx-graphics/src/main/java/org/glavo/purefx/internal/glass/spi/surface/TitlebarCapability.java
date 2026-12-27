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

import org.glavo.purefx.internal.glass.base.geometry.Rect;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional custom caption integration.
@SuppressWarnings("exports")
@NotNullByDefault
public interface TitlebarCapability {
    /// Selects the caption layout.
    void setTitlebarMode(TitlebarMode mode);

    /// Returns the active layout.
    TitlebarMode titlebarMode();

    /// Maps logical client coordinates to native caption behavior.
    void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler);

    /// Requests the native action for a client-drawn caption button.
    /// Hosts without command support and non-button regions have no effect.
    default void activateCaptionButton(NonClientHitRegion button) {}

    /// Returns the logical space reserved for caption buttons.
    Rect captionControlsInset();
}
