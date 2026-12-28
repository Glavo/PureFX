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
import org.glavo.purefx.internal.glass.spi.surface.CursorShape;

/// Portable shapes mapped to public NSCursor selectors.
@NotNullByDefault
public final class MacOSCursorMapper {
    /// Static mapping only.
    private MacOSCursorMapper() {}

    /// HIDE is balanced by unhide when the pointer exits the view.
    public static String selector(CursorShape shape) {
        return switch (shape) {
            case NONE -> "HIDE";
            case POINTER -> "pointingHandCursor";
            case TEXT -> "IBeamCursor";
            case CROSSHAIR -> "crosshairCursor";
            case GRAB -> "openHandCursor";
            case MOVE, GRABBING -> "closedHandCursor";
            case NOT_ALLOWED -> "operationNotAllowedCursor";
            case RESIZE_EW -> "resizeLeftRightCursor";
            case RESIZE_NS -> "resizeUpDownCursor";
            case RESIZE_NESW, RESIZE_NWSE -> "crosshairCursor";
            case DEFAULT, WAIT, PROGRESS -> "arrowCursor";
        };
    }
}
