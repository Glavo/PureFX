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

package org.glavo.purefx.internal.glass.xdg;

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/// AUTO prefers an advertised Wayland session over X11.
@SuppressWarnings("exports")
@NotNullByDefault
public enum XDGDisplayBackend {
    AUTO, WAYLAND, X11;

    public static XDGDisplayBackend configured() {
        return valueOf(System.getProperty("purefx.xdg.backend", "auto").strip().toUpperCase(Locale.ROOT));
    }

    private static boolean hasWayland(Map<String, String> env) {
        return !env.getOrDefault("WAYLAND_SOCKET", "").isBlank() || !env.getOrDefault("WAYLAND_DISPLAY", "").isBlank();
    }

    public boolean prefersWayland(Map<String, String> env) {
        return this == WAYLAND || (this == AUTO && hasWayland(env));
    }

    public static boolean hasDisplay(Map<String, String> env) {
        return hasWayland(env) || !env.getOrDefault("DISPLAY", "").isBlank();
    }

    /// Only AUTO may retry on X11. Keep both causes if neither connection succeeds.
    public <T> T connect(Map<String, String> env, Supplier<T> wayland, Supplier<T> x11) {
        if (!prefersWayland(env)) {
            if (this == AUTO && env.getOrDefault("DISPLAY", "").isBlank())
                throw new UnsupportedOperationException("No Wayland or X11 display");
            return x11.get();
        }
        if (this == WAYLAND || env.getOrDefault("DISPLAY", "").isBlank())
            return wayland.get();
        try {
            return wayland.get();
        } catch (RuntimeException | LinkageError first) {
            try {
                return x11.get();
            } catch (RuntimeException | LinkageError second) {
                second.addSuppressed(first);
                throw second;
            }
        }
    }
}
