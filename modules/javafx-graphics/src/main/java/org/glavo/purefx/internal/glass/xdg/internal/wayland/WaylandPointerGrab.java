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
import org.jetbrains.annotations.Nullable;

/// The pointer press available for drag-and-drop or an interactive window move.
@NotNullByDefault
public final class WaylandPointerGrab<T> {
    private enum Move {
        NONE, PRESSED, DRAGGED, MOVING
    }

    private Move move = Move.NONE;
    private @Nullable T origin;
    private int serial, buttons;

    public @Nullable T origin() {
        return origin;
    }

    public int serial() {
        return serial;
    }

    public int buttons() {
        return buttons;
    }

    public void press(T target, int button, int serial) {
        move = buttons == 0 && button == 1 ? Move.PRESSED : Move.NONE;
        buttons |= button;
        origin = target;
        this.serial = serial;
    }

    public void motion(T target) {
        if (move == Move.PRESSED && target == origin)
            move = Move.DRAGGED;
    }

    public void release(int button) {
        buttons &= ~button;
        if (buttons == 0)
            reset();
    }

    /// Only the pressed surface may hand its grab to the compositor, and only once.
    public boolean beginMove(T target) {
        if (move != Move.DRAGGED || origin != target)
            return false;
        move = Move.MOVING;
        origin = null;
        return true;
    }

    /// A compositor move takes pointer focus and may consume the button release.
    public boolean leave() {
        boolean cancel = move == Move.MOVING;
        if (cancel)
            reset();
        else
            move = Move.NONE;
        return cancel;
    }

    public void reset() {
        move = Move.NONE;
        origin = null;
        buttons = 0;
    }
}
