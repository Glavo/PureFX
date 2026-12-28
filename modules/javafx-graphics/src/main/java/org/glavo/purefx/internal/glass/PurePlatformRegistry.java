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

package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.PlatformFactory;
import com.sun.glass.ui.headless.HeadlessPlatformFactory;

import java.util.ServiceLoader;

public final class PurePlatformRegistry {
    private PurePlatformRegistry() {}

    public static long pointerSize() {
        return java.lang.foreign.ValueLayout.ADDRESS.byteSize();
    }

    public static String defaultPlatform() {
        String os = System.getProperty("os.name");
        if (os.startsWith("Windows"))
            return org.glavo.purefx.internal.ffi.win32.WindowsABI.isSupported() ? "win32" : "headless";
        if (os.startsWith("Mac"))
            return "macos";
        if ((os.equals("Linux") || os.equals("FreeBSD")) &&
                (!System.getenv().getOrDefault("WAYLAND_DISPLAY", "").isBlank()
                        || !System.getenv().getOrDefault("DISPLAY", "").isBlank()))
            return "xdg";
        return "headless";
    }

    public static PlatformFactory create(String platform) {
        return switch (platform) {
            case "headless" -> new HeadlessPlatformFactory();
            case "win32", "xdg", "macos" -> findProvider(platform);
            default -> throw new IllegalArgumentException("Unknown glass.platform: " + platform);
        };
    }

    private static PlatformFactory findProvider(String platform) {
        for (PurePlatformProvider provider : ServiceLoader.load(PurePlatformProvider.class)) {
            if (platform.equals(provider.platform())) {
                return provider.createFactory();
            }
        }
        if (!platform.equals(defaultPlatform())) {
            if ("xdg".equals(platform)) {
                throw new UnsupportedOperationException("The XDG Glass platform requires DISPLAY or WAYLAND_DISPLAY");
            }
            return new HeadlessPlatformFactory();
        }
        return new DesktopFactory(platform);
    }
}
