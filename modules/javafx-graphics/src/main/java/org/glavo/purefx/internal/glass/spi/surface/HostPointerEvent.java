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

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Surface-local pointer sample in logical units on the platform clock.
@SuppressWarnings("exports")
@NotNullByDefault
public record HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                               float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                               int button, int buttonsMask, int modifiersMask, long timestampNanos,
                               HostScrollSource scrollSource, HostScrollPhase scrollPhase,
                               boolean preciseScroll, boolean momentumScroll,
                               float gestureScale, float gestureRotationRadians) {
    /// Requires finite gesture values and a positive incremental scale.
    public HostPointerEvent {
        Objects.requireNonNull(kind);
        Objects.requireNonNull(action);
        Objects.requireNonNull(scrollSource);
        Objects.requireNonNull(scrollPhase);
        if (!Float.isFinite(gestureScale) || gestureScale <= 0 || !Float.isFinite(gestureRotationRadians)) {
            throw new IllegalArgumentException("Invalid gesture transform");
        }
    }

    /// Creates a sample with scroll metadata and an identity gesture transform.
    public HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                            float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                            int button, int buttonsMask, int modifiersMask, long timestampNanos,
                            HostScrollSource scrollSource, HostScrollPhase scrollPhase,
                            boolean preciseScroll, boolean momentumScroll) {
        this(pointerId, kind, action, logicalX, logicalY, scrollDeltaX, scrollDeltaY,
                button, buttonsMask, modifiersMask, timestampNanos, scrollSource, scrollPhase,
                preciseScroll, momentumScroll, 1f, 0f);
    }

    /// Creates a sample without platform scroll metadata.
    public HostPointerEvent(int pointerId, HostPointerKind kind, HostPointerAction action,
                            float logicalX, float logicalY, float scrollDeltaX, float scrollDeltaY,
                            int button, int buttonsMask, int modifiersMask, long timestampNanos) {
        this(pointerId, kind, action, logicalX, logicalY, scrollDeltaX, scrollDeltaY,
                button, buttonsMask, modifiersMask, timestampNanos,
                HostScrollSource.UNKNOWN, HostScrollPhase.NONE, false, false);
    }
}
