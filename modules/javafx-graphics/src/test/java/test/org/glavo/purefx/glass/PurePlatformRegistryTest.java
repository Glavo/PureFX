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

package test.org.glavo.purefx.glass;

import org.glavo.purefx.internal.glass.PurePlatformRegistry;
import org.glavo.purefx.internal.prism.PurePipelineRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PurePlatformRegistryTest {
    @Test
    void aliasesSelectTheSamePlatformAndPipelines() {
        var names = Map.of(" Win32 ", "win32", " WINDOWS ", "win32", "MacOS", "macos", "macOSX", "macos",
                "XDG", "xdg", " Linux ", "xdg", "Gtk", "xdg", " HeadLess ", "headless");
        String previous = System.getProperty("glass.platform");
        try {
            names.forEach((raw, expected) -> {
                assertEquals(expected, PurePlatformRegistry.normalize(raw));
                System.setProperty("glass.platform", raw);
                assertEquals(PurePipelineRegistry.order(expected, PurePlatformRegistry.pointerSize(), null),
                        PurePipelineRegistry.order(null));
            });
        } finally {
            if (previous == null)
                System.clearProperty("glass.platform");
            else
                System.setProperty("glass.platform", previous);
        }
    }

    @Test
    void unixFileSystemsSelectXDGExceptOnMacOS() {
        assertEquals("win32", PurePlatformRegistry.defaultPlatform("Windows 11", '\\'));
        assertEquals("macos", PurePlatformRegistry.defaultPlatform("Mac OS X", '/'));
        assertEquals("xdg", PurePlatformRegistry.defaultPlatform("Other", '/'));
        assertEquals("unsupported", PurePlatformRegistry.defaultPlatform("Other", '\\'));
        assertEquals(PurePlatformRegistry.defaultPlatform(), PurePlatformRegistry.resolvePlatform(null));
    }

    @Test
    void desktopRequiresHostSupport() {
        PurePlatformRegistry.validateDesktop("win32", "Windows", '\\', 8, true);
        PurePlatformRegistry.validateDesktop("win32", "Windows", '\\', 4, true);
        for (String os : List.of("Linux", "FreeBSD", "OpenBSD", "NetBSD", "DragonFly", "SunOS", "illumos",
                "Redox", "AIX", "GNU", "GNU/Hurd")) {
            assertEquals("xdg", PurePlatformRegistry.defaultPlatform(os, '/'));
            PurePlatformRegistry.validateDesktop("xdg", os, '/', 8, false);
        }

        assertUnavailable("win32", "Linux", 8, true, "Linux");
        assertUnavailable("win32", "Windows", 4, false, "stdcall");
        assertUnavailable("xdg", "FreeBSD", 4, false, "64-bit");
        assertUnavailable("xdg", "GNU", 4, false, "64-bit");
        assertUnavailable("unsupported", "Other", 8, false, "Other");
        assertUnavailable("xdg", "Other", 8, false, "Unknown Unix ABI");
    }

    private static void assertUnavailable(String platform, String os, long size, boolean abi, String reason) {
        var error = assertThrows(UnsupportedOperationException.class,
                () -> PurePlatformRegistry.validateDesktop(platform, os, '/', size, abi));
        assertTrue(error.getMessage().contains(reason));
        assertTrue(error.getMessage().contains("-Dglass.platform=headless"));
    }

    @Test
    void haikuDefaultsToSDLAndCanStillSelectXDG() {
        for (String os : List.of("Haiku", "HaikuOS", "Haiku OS")) {
            assertEquals("sdl", PurePlatformRegistry.defaultPlatform(os, '/'));
            PurePlatformRegistry.validateDesktop("sdl", os, '/', 8, false);
            PurePlatformRegistry.validateDesktop("xdg", os, '/', 8, false);
        }
        assertEquals("sdl", PurePlatformRegistry.normalize(" SDL3 "));
        assertEquals(List.of("sw"), PurePipelineRegistry.order("sdl", 8, null));
        PurePlatformRegistry.validateDesktop("sdl", "Other", '/', 8, false);
        assertUnavailable("sdl", "Haiku", 4, false, "64-bit");
    }

    @Test
    void webIsOptInAndDoesNotDependOnDesktopSupport() {
        assertEquals("DesktopFactory", PurePlatformRegistry.create(" WEB ").getClass().getSimpleName());
        assertEquals(List.of("webgl2", "sw"), PurePipelineRegistry.order("web", 4, null));
        assertEquals(List.of("sw"), PurePipelineRegistry.order("web", 8, "sw"));
        assertEquals(List.of("webgl2"), PurePipelineRegistry.order("web", 8, "webgl2"));
        for (String os : List.of("Windows", "Linux", "Mac OS X", "FreeBSD", "Other"))
            assertNotEquals("web", PurePlatformRegistry.defaultPlatform(os, '/'));
    }

    @Test
    void onlyExplicitHeadlessSelectsTheHeadlessFactory() {
        assertEquals("HeadlessPlatformFactory", PurePlatformRegistry.create(" HEADLESS ").getClass().getSimpleName());
        String mismatch = "win32".equals(PurePlatformRegistry.defaultPlatform()) ? "gtk" : "windows";
        assertThrows(UnsupportedOperationException.class, () -> PurePlatformRegistry.create(mismatch));
        var error = assertThrows(IllegalArgumentException.class, () -> PurePlatformRegistry.create("unknown"));
        assertEquals("Unknown glass.platform: unknown", error.getMessage());
    }
}
