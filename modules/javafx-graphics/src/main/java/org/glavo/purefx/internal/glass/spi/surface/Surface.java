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

import org.glavo.purefx.internal.glass.spi.CapabilityProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A host-managed presentation target.
@SuppressWarnings("exports")
@NotNullByDefault
public interface Surface extends CapabilityProvider, AutoCloseable {
    /// Replaces the platform-thread listener or detaches it with null.
    default void setEventListener(@Nullable SurfaceEventListener listener) {}

    /// Stable logical identity.
    long surfaceID();

    /// Incarnation used to reject stale events and feedback.
    long surfaceGeneration();

    /// Current presentation availability.
    SurfaceLifecycleState lifecycleState();

    /// Current geometry and device scale.
    SurfaceMetrics metrics();

    /// Whether delivery can complete without servicing platform messages.
    default boolean supportsIndependentPresentation() {
        return false;
    }

    /// Whether software frames can be delivered independently.
    default boolean supportsIndependentSoftwarePresentation() {
        return supportsIndependentPresentation();
    }

    /// Preferred render-side sampling period, defaulting to 60 Hz.
    default long compositionIntervalNanos() {
        return 16_666_667L;
    }

    /// Updates presentation scheduling.
    void setFramePacing(FramePacingConfig config);

    /// Requests a scheduling opportunity for pending work.
    void requestWakeup();

    /// Retires the target.
    @Override
    void close();
}
