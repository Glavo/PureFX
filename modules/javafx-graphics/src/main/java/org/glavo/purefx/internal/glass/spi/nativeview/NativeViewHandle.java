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

package org.glavo.purefx.internal.glass.spi.nativeview;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.CapabilityProvider;
import org.glavo.purefx.internal.glass.spi.surface.HostKeyEvent;
import java.util.function.Predicate;

/// Platform-thread child slot.
@NotNullByDefault
@SuppressWarnings("exports")
public interface NativeViewHandle extends CapabilityProvider, AutoCloseable {
    /// Stable until removal.
    long viewID();

    /// Applies committed geometry and modal state.
    void updatePlacement(NativeViewPlacement placement);

    /// Transfers keyboard focus to the child.
    void requestFocus();

    /// Allows the host to claim shortcuts first.
    void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> preemptor);

    /// Removes the child once.
    @Override
    void close();

    /// Gives an embedded engine first access to the application shortcut filter.
    default boolean preempt(HostKeyEvent event) {
        return false;
    }

    /// Notifies the attached engine after a platform placement change.
    default void setPlacementListener(@Nullable java.util.function.Consumer<NativeViewPlacement> listener) {}
}
