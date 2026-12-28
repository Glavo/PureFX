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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.jetbrains.annotations.Nullable;

/// Accumulates both axes and the optional finger lift of a single wl_pointer frame.
@NotNullByDefault
public final class WaylandScrollFrame {
    /// Combined axes in the current pointer frame.
    private float pendingScrollDx, pendingScrollDy;

    /// Whether this frame contains an axis sample.
    private boolean hasPendingScroll;

    /// Whether this frame ends a scroll gesture.
    private boolean pendingScrollStop;

    /// Axis source applies only to the current frame.
    private HostScrollSource pendingScrollSource = HostScrollSource.UNKNOWN;

    /// Starts with no axis source.
    public WaylandScrollFrame() {}

    /// Adds one fixed-point sample converted to logical units.
    public void axis(int axis, float delta) {
        if (axis == 0)
            pendingScrollDy += delta;
        else
            pendingScrollDx += delta;
        hasPendingScroll = true;
    }

    /// Decodes wl_pointer.axis_source for all samples in the frame.
    public void source(int code) {
        pendingScrollSource = switch (code) {
            case 0, 3 -> HostScrollSource.WHEEL;
            case 1 -> HostScrollSource.TRACKPAD;
            case 2 -> HostScrollSource.CONTINUOUS;
            default -> HostScrollSource.UNKNOWN;
        };
    }

    /// Records a lift even if no final distance was sent.
    public void stop() {
        pendingScrollStop = true;
    }

    /// Forgets the previous frame even if only the source was supplied.
    public void reset() {
        pendingScrollDx = pendingScrollDy = 0;
        hasPendingScroll = pendingScrollStop = false;
        pendingScrollSource = HostScrollSource.UNKNOWN;
    }

    /// Returns the combined scroll sample or null for a frame with no axes or stops.
    public @Nullable HostPointerEvent finish(float x, float y, int buttons, int modifiers) {
        if (!hasPendingScroll && !pendingScrollStop) {
            reset();
            return null;
        }
        boolean precise = pendingScrollSource == HostScrollSource.TRACKPAD
                || pendingScrollSource == HostScrollSource.CONTINUOUS;
        var phase = pendingScrollStop ? HostScrollPhase.ENDED
                : precise ? HostScrollPhase.CHANGED : HostScrollPhase.NONE;
        var event = new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL, x, y, pendingScrollDx,
                pendingScrollDy,
                0, buttons, modifiers, System.nanoTime(), pendingScrollSource, phase, precise, false);
        reset();
        return event;
    }
}
