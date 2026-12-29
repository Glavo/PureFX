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

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Chooses the most specific available DPI API for each operation.
@NotNullByDefault
final class Win32DPI {
    private static final int OVERRIDE = Math.round(96 *
            org.glavo.purefx.internal.glass.DesktopScale.override("glass.win.uiScale"));

    /// Static access only.
    private Win32DPI() {}

    /// Leaves an existing process policy in place if Windows rejects the request.
    static void initialize() {
        if (SetProcessDpiAwarenessContext.available()
                && SetProcessDpiAwarenessContext.number(MemorySegment.ofAddress(-4)) != 0)
            return;
        if (SetProcessDpiAwareness.available() && SetProcessDpiAwareness.number(2) >= 0)
            return;
        if (SetProcessDPIAware.available()) {
            SetProcessDPIAware.number();
        }
    }

    /// Uses the screen DC on systems without a process DPI query.
    static int system() {
        return OVERRIDE > 0 ? OVERRIDE : nativeSystem();
    }

    /// System metrics are independent of the JavaFX UI scale override.
    static int nativeSystem() {
        if (GetDpiForSystem.available()) {
            int dpi = GetDpiForSystem.number();
            if (dpi > 0)
                return dpi;
        }
        var dc = GetDC.pointer(NULL);
        if (dc.address() == 0)
            return 96;
        try {
            int dpi = GetDeviceCaps.number(dc, 88); // LOGPIXELSX
            return dpi > 0 ? dpi : 96;
        } finally {
            ReleaseDC.number(NULL, dc);
        }
    }

    /// Returns the monitor's effective DPI or the supplied system DPI.
    static int monitor(MemorySegment monitor, Arena arena, int fallback) {
        if (OVERRIDE > 0)
            return OVERRIDE;
        if (monitor.address() != 0 && GetDpiForMonitor.available()) {
            var dpi = arena.allocate(JAVA_INT, 2);
            if (GetDpiForMonitor.number(monitor, 0, dpi, dpi.asSlice(4)) == 0) {
                int x = dpi.get(JAVA_INT, 0);
                if (x > 0)
                    return x;
            }
        }
        return fallback > 0 ? fallback : system();
    }

    /// Prefers the window's own awareness context over the nearest monitor.
    static int window(MemorySegment hwnd) {
        if (OVERRIDE > 0)
            return OVERRIDE;
        if (GetDpiForWindow.available()) {
            int dpi = GetDpiForWindow.number(hwnd);
            if (dpi > 0)
                return dpi;
        }
        if (!GetDpiForMonitor.available())
            return system();
        try (var arena = Arena.ofConfined()) {
            return monitor(MonitorFromWindow.pointer(hwnd, 2), arena, 0);
        }
    }

    /// Converts a client rectangle to its outer frame size.
    static void adjust(MemorySegment rect, int style, int dpi) {
        if (AdjustWindowRectExForDpi.available())
            AdjustWindowRectExForDpi.check(rect, style, 0, 0, dpi);
        else
            AdjustWindowRectEx.check(rect, style, 0, 0);
    }

    /// Returns a physical non-client metric.
    static int metric(int index, int dpi) {
        return GetSystemMetricsForDpi.available() ? GetSystemMetricsForDpi.number(index, dpi)
                : GetSystemMetrics.number(index);
    }
}
