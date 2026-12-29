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

import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;
import org.glavo.purefx.internal.glass.xdg.internal.XDGConnection;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/// AUTO uses advertised sessions when available and probes both protocols otherwise.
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

    private static boolean hasX11(Map<String, String> env) {
        return !env.getOrDefault("DISPLAY", "").isBlank();
    }

    public boolean prefersWayland(Map<String, String> env) {
        return this == WAYLAND || (this == AUTO && (hasWayland(env) || !hasX11(env)));
    }

    boolean isAdvertised(Map<String, String> env) {
        return (this != X11 && hasWayland(env)) || (this != WAYLAND && hasX11(env));
    }

    public XDGConnection acquireConnection(boolean renderer) {
        return connect(System.getenv(),
                () -> XDGConnection.acquire(NativeSurfaceKind.WAYLAND_SURFACE, renderer),
                () -> XDGConnection.acquire(NativeSurfaceKind.XCB_WINDOW, renderer));
    }

    /// Only AUTO may retry on X11. Keep both causes if neither connection succeeds.
    public <T> T connect(Map<String, String> env, Supplier<T> wayland, Supplier<T> x11) {
        if (!prefersWayland(env)) {
            return x11.get();
        }
        if (this == WAYLAND || (hasWayland(env) && !hasX11(env))) {
            return wayland.get();
        }
        // In-process servers such as HaiWay can accept a default connection without a socket name.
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
