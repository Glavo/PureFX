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

import org.glavo.purefx.internal.glass.spi.surface.HostScrollPhase;
import org.jetbrains.annotations.*;

/// Device-independent translations of AppKit input codes.
@NotNullByDefault
public final class MacOSKeymap {
    /// Static translation only.
    private MacOSKeymap() {}

    /// Virtual keys indexed by Carbon scan code.
    private static final int @Unmodifiable [] KEYS = {
        65, 83, 68, 70, 72, 71, 90, 88, 67, 86, 0, 66, 81, 87, 69, 82,
        89, 84, 49, 50, 51, 52, 54, 53, 61, 57, 55, 45, 56, 48, 93, 79,
        85, 91, 73, 80, 10, 76, 74, 222, 75, 59, 92, 44, 47, 78, 77, 46,
        9, 32, 192, 8, 10, 27, 768, 768, 16, 20, 18, 17, 16, 18, 17, 0,
        0xf004, 110, 0, 106, 0, 107, 0, 144, 447, 448, 449, 111, 10, 0, 109, 0xf005,
        0xf006, 61, 96, 97, 98, 99, 100, 101, 102, 103, 0xf007, 104, 105, 0, 0, 0,
        116, 117, 118, 114, 119, 120, 0, 122, 0, 0xf000, 0xf003, 0xf001, 0, 121, 0, 123,
        0, 0xf002, 155, 36, 33, 127, 115, 35, 113, 34, 112, 37, 39, 40, 38, 0
    };

    /// Returns zero for unknown scan codes.
    public static int key(int code) {
        return code >= 0 && code < KEYS.length ? KEYS[code] : 0;
    }

    public static int scanCode(int key) {
        if (key == 0)
            return -1;
        for (int i = 0; i < KEYS.length; i++)
            if (KEYS[i] == key)
                return i;
        return -1;
    }

    /// Converts Shift, Control, Option and Command flags.
    public static int modifiers(long flags) {
        return (int) (flags >>> 17) & 15;
    }

    /// Terminal bits take precedence in a combined AppKit phase mask.
    public static HostScrollPhase scrollPhase(int phase) {
        if ((phase & 16) != 0)
            return HostScrollPhase.CANCELLED;
        if ((phase & 8) != 0)
            return HostScrollPhase.ENDED;
        if ((phase & 1) != 0)
            return HostScrollPhase.BEGAN;
        if ((phase & 6) != 0)
            return HostScrollPhase.CHANGED;
        return (phase & 32) != 0 ? HostScrollPhase.MAY_BEGIN : HostScrollPhase.NONE;
    }
}
