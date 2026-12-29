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

package test.org.glavo.purefx.glass.macos;

import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.macos.MacOSPlatformHost;
import org.glavo.purefx.internal.glass.macos.internal.MacOSAppearanceParser;
import org.glavo.purefx.internal.glass.macos.internal.MacOSDisplayMapper;
import org.glavo.purefx.internal.glass.macos.internal.MacOSIMEState;
import org.glavo.purefx.internal.glass.macos.internal.MacOSKeymap;
import org.glavo.purefx.internal.glass.macos.internal.MacOSMenuShortcut;
import org.glavo.purefx.internal.glass.macos.internal.MacOSObjC;
import org.glavo.purefx.internal.glass.macos.internal.MacOSStructs;
import org.glavo.purefx.internal.glass.macos.internal.MacOSVersion;
import org.glavo.purefx.internal.glass.spi.host.ColorScheme;
import org.glavo.purefx.internal.glass.spi.ime.IMEEvent;
import org.glavo.purefx.internal.glass.spi.ime.IMEEventKind;
import org.glavo.purefx.internal.glass.spi.ime.IMEInputMode;
import org.glavo.purefx.internal.glass.spi.surface.HostScrollPhase;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static java.lang.foreign.MemorySegment.NULL;
import static org.junit.jupiter.api.Assertions.*;

class MacOSHostTest {
    @Test
    void applicationMenuUsesTheGlassNameAndStandardCommands() {
        var commands = MacOSPlatformHost.applicationCommands("Sample App");
        assertEquals(List.of("About Sample App", "", "Hide Sample App", "Hide Others", "Show All", "", "Quit Sample App"),
                commands.stream().map(MacOSPlatformHost.MenuCommand::title).toList());
        assertEquals(List.of("orderFrontStandardAboutPanel:", "", "hide:", "hideOtherApplications:",
                        "unhideAllApplications:", "", "quitRequested:"),
                commands.stream().map(MacOSPlatformHost.MenuCommand::selector).toList());
        long command = 1L << 20;
        long option = 1L << 19;
        assertEquals(new MacOSMenuShortcut("h", command), MacOSMenuShortcut.parse(commands.get(2).shortcut()));
        assertEquals(new MacOSMenuShortcut("h", command | option), MacOSMenuShortcut.parse(commands.get(3).shortcut()));
        assertEquals(new MacOSMenuShortcut("", 0), MacOSMenuShortcut.parse(commands.get(4).shortcut()));
        assertEquals(new MacOSMenuShortcut("q", command), MacOSMenuShortcut.parse(commands.getLast().shortcut()));
    }

    @Test
    void dispatchesAggregateAndScalarResultsByArchitecture() {
        for (String cpu : List.of("amd64", "x86_64")) {
            for (String code : List.of("R", "RRp", "V"))
                assertEquals("objc_msgSend_stret", MacOSObjC.messenger(cpu, code));
            for (String code : List.of("P", "PPp", "N", "d", "f", "p", "vR"))
                assertEquals("objc_msgSend", MacOSObjC.messenger(cpu, code));
        }
        for (String code : List.of("R", "RRp", "P", "V", "d", "f"))
            assertEquals("objc_msgSend", MacOSObjC.messenger("aarch64", code));
        assertEquals(32, MacOSStructs.RECT.byteSize());
        assertEquals(16, MacOSStructs.POINT.byteSize());
        assertEquals(16, MacOSStructs.RANGE.byteSize());
        if (!MacOSPlatformHost.isAvailable()) {
            assertThrows(UnsupportedOperationException.class,
                    () -> MacOSPlatformHost.runOnMainThread(() -> fail("Unexpected AppKit launch")));
        }
    }

    @Test
    void callbackFailuresCannotEscapeAcrossTheNativeBoundary() throws Throwable {
        var current = Thread.currentThread();
        var saved = current.getUncaughtExceptionHandler();
        var errors = new ArrayList<Throwable>();
        current.setUncaughtExceptionHandler((thread, failure) -> {
            errors.add(failure);
            throw new AssertionError("Failure during reporting");
        });
        try (var arena = Arena.ofConfined()) {
            MacOSObjC.Callback broken = _ -> {
                throw new AssertionError("Callback failure");
            };
            var rect = MacOSObjC.callbackHandle("RppNp", broken);
            var result = (MemorySegment) rect.invokeExact(NULL, NULL, arena.allocate(MacOSStructs.RANGE), NULL);
            assertEquals(-1, result.mismatch(arena.allocate(MacOSStructs.RECT)));
            var bool = MacOSObjC.callbackHandle("bpp", _ -> "wrong type");
            assertEquals((byte) 0, (byte) bool.invokeExact(NULL, NULL));
            var pointer = MacOSObjC.callbackHandle("ppp", broken);
            assertEquals(NULL, (MemorySegment) pointer.invokeExact(NULL, NULL));
            MacOSObjC.callbackHandle("vp", broken).invokeExact(NULL);
            assertEquals(4, errors.size());
            assertInstanceOf(ClassCastException.class, errors.get(1));
        } finally {
            current.setUncaughtExceptionHandler(saved);
        }
    }

    @Test
    void retainsDesktopPointsAcrossRetinaConversion() {
        var mapper = new MacOSDisplayMapper(900);
        var upperLeft = new Rect(-1440, 900, 1440, 900);
        assertEquals(new Rect(-1440, -900, 1440, 900), mapper.flip(upperLeft));
        assertEquals(upperLeft, mapper.flip(mapper.flip(upperLeft)));
        assertEquals(new IntRect(-2880, -1800, 2880, 1800), mapper.physical(upperLeft, 2));
    }

    @Test
    void tracksMarkedTextAsUTF16AndDoesNotReenterDiscard() {
        var events = new ArrayList<IMEEvent>();
        var discards = new ArrayList<Boolean>();
        MacOSIMEState[] state = new MacOSIMEState[1];
        var ime = state[0] = new MacOSIMEState(() -> {
            discards.add(true);
            state[0].unmarkFromNative();
        });
        ime.setListener(events::add);
        ime.setActive(true, IMEInputMode.TEXT);
        ime.updateSurroundingText("abc", 10, 2, 2);
        ime.setMarkedText("\ud83d\ude00\u4e2d", 2, 1, -1, 0);
        assertEquals(12, ime.origin);
        assertEquals(14, ime.start);
        assertEquals(15, ime.end);
        ime.insertText("\u4e2d", 2, 3);
        assertEquals(5, events.getLast().replaceEndUTF16());
        ime.setMarkedText("a", 1, 0, -1, 0);
        ime.setActive(true, IMEInputMode.PASSWORD);
        ime.setMarkedText("b", 1, 0, -1, 0);
        assertEquals(List.of(IMEEventKind.START_COMPOSITION, IMEEventKind.UPDATE_PREEDIT, IMEEventKind.COMMIT,
                IMEEventKind.START_COMPOSITION, IMEEventKind.UPDATE_PREEDIT, IMEEventKind.CANCEL),
                events.stream().map(IMEEvent::kind).toList());
        assertEquals(1, discards.size());
    }

    @Test
    void mapsLegacyAndModernSettingsAndShortcuts() {
        assertTrue(MacOSVersion.parse("10.9.5").isAtLeast(10, 9));
        assertFalse(MacOSVersion.parse("10.9.5").isAtLeast(10, 10));
        assertFalse(MacOSVersion.parse("unknown").isAtLeast(10, 9));
        int accent = MacOSAppearanceParser.argb(-1, 0.5, 2);
        var result = MacOSAppearanceParser.parse("NSAppearanceNameHighContrastDarkAqua", false, true, accent);
        assertEquals(0xff0080ff, result.accentARGB());
        assertEquals(ColorScheme.DARK, result.colorScheme());
        assertTrue(result.highContrast());
        assertTrue(result.reducedMotion());
        assertEquals("\uf70f", MacOSMenuShortcut.parse("Cmd+F12").key());
        assertEquals("\uf700", MacOSMenuShortcut.parse("Control+Up").key());
        assertEquals(36, MacOSKeymap.scanCode('\n'));
        assertEquals(0x300, MacOSKeymap.key(55));
        assertEquals(0x7f, MacOSKeymap.key(117));
        assertEquals(-1, MacOSKeymap.scanCode(0));
        var key = MacOSMenuShortcut.parse("Cmd+Shift+K");
        assertEquals("k", key.key());
        assertEquals(9, MacOSKeymap.modifiers(key.modifiers()));
        assertEquals(HostScrollPhase.CANCELLED, MacOSKeymap.scrollPhase(16 | 2));
    }
}
