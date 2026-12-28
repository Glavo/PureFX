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

package org.glavo.purefx.internal.glass.macos;

import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import org.glavo.purefx.internal.glass.DesktopRobotInput;
import org.glavo.purefx.internal.glass.macos.internal.MacOSKeymap;
import org.glavo.purefx.internal.glass.macos.internal.MacOSStructs;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// CoreGraphics event coordinates are top-left logical desktop points.
final class MacOSRobot implements DesktopRobotInput {
    private int buttons;
    private long modifiers;

    private static MemorySegment position(Arena arena) {
        var event = (MemorySegment) call("CGEventCreate", NULL);
        if (event.address() == 0)
            throw new IllegalStateException("Cannot read cursor position");
        try {
            return (MemorySegment) call("CGEventGetLocation", arena, event);
        } finally {
            call("CFRelease", event);
        }
    }

    @Override
    public double x() {
        try (var arena = Arena.ofConfined()) {
            return MacOSStructs.at(position(arena), 0);
        }
    }

    @Override
    public double y() {
        try (var arena = Arena.ofConfined()) {
            return MacOSStructs.at(position(arena), 1);
        }
    }

    private static void post(MemorySegment event, long flags) {
        if (event.address() == 0)
            throw new IllegalStateException("Cannot create CoreGraphics event");
        try {
            if (available("CGPreflightPostEventAccess") && (byte) call("CGPreflightPostEventAccess") == 0)
                throw new SecurityException("Posting input requires macOS Accessibility permission");
            call("CGEventSetFlags", event, flags);
            call("CGEventPost", 0, event);
        } finally {
            call("CFRelease", event);
        }
    }

    @Override
    public void key(KeyCode code, boolean down) {
        int key = switch (code) {
            case META, WINDOWS -> KeyCode.COMMAND.getCode();
            case ALT_GRAPH -> KeyCode.ALT.getCode();
            default -> code.getCode();
        };
        int scan = MacOSKeymap.scanCode(key);
        if (scan < 0)
            throw new IllegalArgumentException("Unmapped macOS key " + code);
        long bit = switch (code) {
            case SHIFT -> 1L << 17;
            case CONTROL -> 1L << 18;
            case ALT, ALT_GRAPH -> 1L << 19;
            case META, COMMAND, WINDOWS -> 1L << 20;
            default -> 0L;
        };
        long flags = down ? modifiers | bit : modifiers & ~bit;
        post((MemorySegment) call("CGEventCreateKeyboardEvent", NULL, (short) scan, (byte) (down ? 1 : 0)), flags);
        modifiers = flags;
    }

    @Override
    public void button(MouseButton button, boolean down) {
        int index = switch (button) {
            case PRIMARY -> 0;
            case SECONDARY -> 1;
            case MIDDLE -> 2;
            case BACK -> 3;
            case FORWARD -> 4;
            default -> throw new IllegalArgumentException("Invalid mouse button");
        };
        int type = (index == 0 ? 1 : index == 1 ? 3 : 25) + (down ? 0 : 1);
        try (var arena = Arena.ofConfined()) {
            post((MemorySegment) call("CGEventCreateMouseEvent", NULL, type, position(arena), index), modifiers);
        }
        buttons = down ? buttons | 1 << index : buttons & ~(1 << index);
    }

    @Override
    public void move(double x, double y) {
        int index = buttons == 0 ? 0 : Integer.numberOfTrailingZeros(buttons);
        int type = buttons == 0 ? 5 : index == 0 ? 6 : index == 1 ? 7 : 27;
        try (var arena = Arena.ofConfined()) {
            post((MemorySegment) call("CGEventCreateMouseEvent", NULL, type, MacOSStructs.box(arena, x, y), index),
                    modifiers);
        }
    }

    @Override
    public void wheel(int steps) {
        post((MemorySegment) call("CGEventCreateScrollWheelEvent", NULL, 1, 1, -steps), modifiers);
    }
}
