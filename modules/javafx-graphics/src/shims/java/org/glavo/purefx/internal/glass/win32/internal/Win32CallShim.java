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

package org.glavo.purefx.internal.glass.win32.internal;

import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;

/// Test shim exposing package-private Win32 FFM binding sharing and lazy spread dispatch.
public final class Win32CallShim {
    private Win32CallShim() {}

    public static int currentThreadId() {
        return Call.GetCurrentThreadId.number();
    }

    public static int dpiForSystem() {
        return Call.GetDpiForSystem.number();
    }

    public static boolean sameExactHandleForZeroArgIntCalls() {
        MethodHandle first = Call.GetCurrentThreadId.exactHandle();
        MethodHandle second = Call.GetDpiForSystem.exactHandle();
        return first == second;
    }

    public static boolean killTimerExactHasNoSpreadAdapter() {
        Call.KillTimer.exactInt(MemorySegment.NULL, 0L);
        return !Call.KillTimer.hasSpreadAdapter();
    }
}
