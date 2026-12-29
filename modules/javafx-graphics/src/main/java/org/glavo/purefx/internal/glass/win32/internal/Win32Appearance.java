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

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.glass.spi.host.ColorScheme;
import org.glavo.purefx.internal.glass.spi.host.SystemAppearance;
import org.glavo.purefx.internal.glass.spi.host.SystemAppearanceCapability;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static org.glavo.purefx.internal.glass.win32.internal.Win32ABI.NON_CLIENT_METRICS;
import static java.lang.foreign.MemoryLayout.PathElement.groupElement;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Application theme and accessibility settings of the current Windows user.
@NotNullByDefault
public final class Win32Appearance implements SystemAppearanceCapability {
    private static final int SPI_GETNONCLIENTMETRICS = 0x0029;
    private static final int SPI_GETFONTSMOOTHINGCONTRAST = 0x200C;

    /// Last observed settings.
    private SystemAppearance current = read();

    /// Optional platform-thread observer.
    private @Nullable Consumer<SystemAppearance> listener;

    Win32Appearance() {}

    private static boolean canReadFontSettings() {
        return WindowsABI.isSupported() && Win32Appearance.class.getModule().isNativeAccessEnabled();
    }

    public static float lcdContrast() {
        if (!canReadFontSettings())
            return 1.3f;
        try (var arena = Arena.ofConfined()) {
            var value = arena.allocate(JAVA_INT);
            if (SystemParametersInfoW.number(SPI_GETFONTSMOOTHINGCONTRAST, 0, value, 0) != 0) {
                int contrast = value.get(JAVA_INT, 0);
                if (contrast > 0)
                    return contrast / 1000f;
            }
        } catch (LinkageError | UnsupportedOperationException unavailable) {
            return 1.3f;
        }
        return 1.3f;
    }

    /// Returns the current user's message font family, or null if Windows cannot provide it.
    public static @Nullable String messageFontFamily() {
        if (!canReadFontSettings())
            return null;
        try (var arena = Arena.ofConfined()) {
            var metrics = arena.allocate(NON_CLIENT_METRICS);
            if (!readMetrics(metrics))
                return null;
            var font = groupElement("lfMessageFont");
            var face = groupElement("lfFaceName");
            long offset = NON_CLIENT_METRICS.byteOffset(font, face);
            long length = NON_CLIENT_METRICS.select(font, face).byteSize();
            String family = metrics.asSlice(offset, length).getString(0, UTF_16LE);
            return family.isBlank() ? null : family;
        } catch (LinkageError | UnsupportedOperationException unavailable) {
            return null;
        }
    }

    /// Returns the message font height in logical pixels.
    public static float messageFontSize() {
        if (!canReadFontSettings())
            return 13f;
        try (var arena = Arena.ofConfined()) {
            var metrics = arena.allocate(NON_CLIENT_METRICS);
            if (readMetrics(metrics)) {
                long offset = NON_CLIENT_METRICS.byteOffset(groupElement("lfMessageFont"), groupElement("lfHeight"));
                int height = metrics.get(JAVA_INT, offset);
                if (height < 0)
                    return -height * (96f / Win32DPI.nativeSystem());
            }
        } catch (LinkageError | UnsupportedOperationException unavailable) {
            return 13f;
        }
        return 13f;
    }

    private static boolean readMetrics(MemorySegment metrics) {
        return readMetrics(metrics, (int) metrics.byteSize())
                || readMetrics(metrics, (int) NON_CLIENT_METRICS.byteOffset(groupElement("iPaddedBorderWidth")));
    }

    private static boolean readMetrics(MemorySegment metrics, int size) {
        metrics.set(JAVA_INT, 0, size);
        return SystemParametersInfoW.number(SPI_GETNONCLIENTMETRICS, size, metrics, 0) != 0;
    }

    /// Falls back to light colors and normal motion when settings are inaccessible.
    private static SystemAppearance read() {
        try (var arena = Arena.ofConfined();
                @Nullable
                var key = Win32Registry.open(0x80000001,
                        "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", arena)) {
            boolean dark = key != null && key.number("AppsUseLightTheme", 1, arena) == 0;
            var value = arena.allocate(JAVA_INT);
            var contrast = arena.allocate(Win32ABI.CURRENT.contrast);
            int size = (int) contrast.byteSize();
            contrast.set(JAVA_INT, 0, size);
            boolean high = SystemParametersInfoW.number(0x42, size, contrast, 0) != 0
                    && (contrast.get(JAVA_INT, 4) & 1) != 0;
            boolean reduced = SystemParametersInfoW.number(0x1042, 0, value, 0) != 0 && value.get(JAVA_INT, 0) == 0;
            return new SystemAppearance(dark ? ColorScheme.DARK : ColorScheme.LIGHT, high, reduced, accent(arena));
        }
    }

    private static @Nullable Integer accent(Arena arena) {
        try (var dwm = Win32Registry.open(0x80000001, "Software\\Microsoft\\Windows\\DWM", arena)) {
            if (dwm != null) {
                int abgr = dwm.number("AccentColor", 0, arena);
                if (abgr != 0)
                    return 0xff000000 | Integer.reverseBytes(abgr) >>> 8;
            }
        }
        var color = arena.allocate(JAVA_INT);
        if (DwmGetColorizationColor.available()
                && DwmGetColorizationColor.number(color, arena.allocate(JAVA_INT)) == 0) {
            return 0xff000000 | color.get(JAVA_INT, 0);
        }
        return null;
    }

    /// Publishes only changes to the effective preferences.
    void refresh() {
        var next = read();
        if (!next.equals(current)) {
            current = next;
            if (listener != null)
                listener.accept(next);
        }
    }

    /// Returns the latest snapshot.
    @Override
    public SystemAppearance currentAppearance() {
        return current;
    }

    /// Replaces or clears the observer.
    @Override
    public void setListener(@Nullable Consumer<SystemAppearance> listener) {
        this.listener = listener;
    }
}
