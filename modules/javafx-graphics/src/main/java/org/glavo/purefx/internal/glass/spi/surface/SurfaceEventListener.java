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

/// Receives surface notifications on the platform main thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SurfaceEventListener {
    /// Updates the client area and device scale together.
    default void onMetricsChanged(SurfaceMetrics metrics) {}

    /// Reports a change in presentation availability.
    default void onLifecycleChanged(SurfaceLifecycleState state) {}

    /// Allows the application to accept or veto a close request.
    default void onCloseRequested() {}

    /// Reports platform keyboard focus.
    default void onFocusChanged(boolean focused) {}

    /// Requests a redraw, including during modal resize.
    default void onPaintRequested() {}

    /// Delivers one pointer sample.
    default void onPointerEvent(HostPointerEvent event) {}

    /// Delivers one key or text event.
    default void onKeyEvent(HostKeyEvent event) {}

    default void onMoved() {}

    default void onWindowStateChanged(boolean minimized, boolean maximized) {}
}
