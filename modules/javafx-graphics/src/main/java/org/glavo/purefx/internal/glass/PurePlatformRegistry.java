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

import org.glavo.purefx.internal.ffi.UnixABI;
import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.glass.xdg.XDGPlatformHost;

import java.io.File;
import java.util.Locale;
import java.util.ServiceLoader;

public final class PurePlatformRegistry {
    private PurePlatformRegistry() {}

    public static long pointerSize() {
        return java.lang.foreign.ValueLayout.ADDRESS.byteSize();
    }

    public static String normalize(String raw) {
        String name = raw.strip().toLowerCase(Locale.ROOT);
        return switch (name) {
            case "windows" -> "win32";
            case "macosx" -> "macos";
            case "linux", "gtk" -> "xdg";
            case "sdl3" -> "sdl";
            default -> name;
        };
    }

    public static String resolvePlatform(String raw) {
        return raw == null || raw.isBlank() ? defaultPlatform() : normalize(raw);
    }

    public static String defaultPlatform() {
        return defaultPlatform(System.getProperty("os.name"), File.separatorChar);
    }

    public static String defaultPlatform(String os, char separator) {
        if (os.startsWith("Windows"))
            return "win32";
        if (os.startsWith("Mac"))
            return "macos";
        if (os.equalsIgnoreCase("Haiku") || os.equalsIgnoreCase("HaikuOS") || os.equalsIgnoreCase("Haiku OS"))
            return "sdl";
        return separator == '/' ? "xdg" : "unsupported";
    }

    public static PlatformFactory create(String platform) {
        String name = resolvePlatform(platform);
        if ("headless".equals(name))
            return new HeadlessPlatformFactory();
        if ("web".equals(name))
            return new DesktopFactory(name);
        for (PurePlatformProvider provider : ServiceLoader.load(PurePlatformProvider.class)) {
            if (name.equalsIgnoreCase(provider.platform()))
                return provider.createFactory();
        }
        switch (name) {
            case "win32", "xdg", "macos", "sdl", "unsupported" -> validateDesktop(name);
            default -> throw new IllegalArgumentException("Unknown glass.platform: " + platform);
        }
        if ("xdg".equals(name)) {
            XDGPlatformHost.checkDefaultDisplay();
        }
        return new DesktopFactory(name);
    }

    public static void validateDesktop(String name) {
        validateDesktop(name, System.getProperty("os.name"), File.separatorChar, pointerSize(),
                !"win32".equals(name) || WindowsABI.isSupported());
    }

    public static void validateDesktop(String name, String os, char separator, long pointerSize,
                                       boolean windowsAbiSupported) {
        if ("sdl".equals(name)) {
            if (pointerSize != 8)
                throw unsupported("SDL desktop requires a 64-bit JVM");
            return;
        }
        String platform = defaultPlatform(os, separator);
        if ("unsupported".equals(name) || !name.equals(platform) && !("xdg".equals(name) && "sdl".equals(platform)))
            throw unsupported("Glass platform " + name + " is unavailable on " + os);
        if ("win32".equals(name) && !windowsAbiSupported)
            throw unsupported("32-bit Windows desktop requires Encore JDK"
                    + " (jdk.encore.foreign.ExtendedLinkerOptions.stdcall)");
        if ("xdg".equals(name)) {
            if (pointerSize != 8)
                throw unsupported("XDG desktop requires a 64-bit JVM");
            try {
                UnixABI.forOS(os);
            } catch (UnsupportedOperationException ex) {
                throw unsupported(ex.getMessage());
            }
        }
    }

    private static UnsupportedOperationException unsupported(String message) {
        return new UnsupportedOperationException(message + "; pass -Dglass.platform=headless for offscreen rendering");
    }
}
