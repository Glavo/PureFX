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
import org.glavo.purefx.internal.glass.macos.MacosPlatformHost;
import org.glavo.purefx.internal.glass.macos.internal.MacosAppearanceParser;
import org.glavo.purefx.internal.glass.macos.internal.MacosDisplayMapper;
import org.glavo.purefx.internal.glass.macos.internal.MacosImeState;
import org.glavo.purefx.internal.glass.macos.internal.MacosKeymap;
import org.glavo.purefx.internal.glass.macos.internal.MacosMenuShortcut;
import org.glavo.purefx.internal.glass.macos.internal.MacosObjc;
import org.glavo.purefx.internal.glass.macos.internal.MacosStructs;
import org.glavo.purefx.internal.glass.macos.internal.MacosVersion;
import org.glavo.purefx.internal.glass.spi.host.ColorScheme;
import org.glavo.purefx.internal.glass.spi.ime.ImeEvent;
import org.glavo.purefx.internal.glass.spi.ime.ImeEventKind;
import org.glavo.purefx.internal.glass.spi.ime.ImeInputMode;
import org.glavo.purefx.internal.glass.spi.surface.HostScrollPhase;
import org.junit.jupiter.api.Test;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static java.lang.foreign.MemorySegment.NULL;
import static org.junit.jupiter.api.Assertions.*;

class MacosHostTest {
    @Test
    void dispatchesAggregateAndScalarResultsByArchitecture() {
        for (String cpu : List.of("amd64", "x86_64")) {
            for (String code : List.of("R", "RRp", "V"))
                assertEquals("objc_msgSend_stret", MacosObjc.messenger(cpu, code));
            for (String code : List.of("P", "PPp", "N", "d", "f", "p", "vR"))
                assertEquals("objc_msgSend", MacosObjc.messenger(cpu, code));
        }
        for (String code : List.of("R", "RRp", "P", "V", "d", "f"))
            assertEquals("objc_msgSend", MacosObjc.messenger("aarch64", code));
        assertEquals(32, MacosStructs.RECT.byteSize());
        assertEquals(16, MacosStructs.POINT.byteSize());
        assertEquals(16, MacosStructs.RANGE.byteSize());
        if (!MacosPlatformHost.isAvailable()) {
            assertThrows(UnsupportedOperationException.class,
                    () -> MacosPlatformHost.runOnMainThread(() -> fail("Unexpected AppKit launch")));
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
            MacosObjc.Callback broken = _ -> { throw new AssertionError("Callback failure"); };
            var rect = MacosObjc.callbackHandle("RppNp", broken);
            var result = (MemorySegment) rect.invokeExact(NULL, NULL, arena.allocate(MacosStructs.RANGE), NULL);
            assertEquals(-1, result.mismatch(arena.allocate(MacosStructs.RECT)));
            var bool = MacosObjc.callbackHandle("bpp", _ -> "wrong type");
            assertEquals((byte) 0, (byte) bool.invokeExact(NULL, NULL));
            var pointer = MacosObjc.callbackHandle("ppp", broken);
            assertEquals(NULL, (MemorySegment) pointer.invokeExact(NULL, NULL));
            MacosObjc.callbackHandle("vp", broken).invokeExact(NULL);
            assertEquals(4, errors.size());
            assertInstanceOf(ClassCastException.class, errors.get(1));
        } finally {
            current.setUncaughtExceptionHandler(saved);
        }
    }

    @Test
    void retainsDesktopPointsAcrossRetinaConversion() {
        var mapper = new MacosDisplayMapper(900);
        var upperLeft = new Rect(-1440, 900, 1440, 900);
        assertEquals(new Rect(-1440, -900, 1440, 900), mapper.flip(upperLeft));
        assertEquals(upperLeft, mapper.flip(mapper.flip(upperLeft)));
        assertEquals(new IntRect(-2880, -1800, 2880, 1800), mapper.physical(upperLeft, 2));
    }

    @Test
    void tracksMarkedTextAsUtf16AndDoesNotReenterDiscard() {
        var events = new ArrayList<ImeEvent>();
        var discards = new ArrayList<Boolean>();
        MacosImeState[] state = new MacosImeState[1];
        var ime = state[0] = new MacosImeState(() -> {
            discards.add(true);
            state[0].unmarkFromNative();
        });
        ime.setListener(events::add);
        ime.setActive(true, ImeInputMode.TEXT);
        ime.updateSurroundingText("abc", 10, 2, 2);
        ime.setMarkedText("\ud83d\ude00\u4e2d", 2, 1, -1, 0);
        assertEquals(12, ime.origin);
        assertEquals(14, ime.start);
        assertEquals(15, ime.end);
        ime.insertText("\u4e2d", 2, 3);
        assertEquals(5, events.getLast().replaceEndUtf16());
        ime.setMarkedText("a", 1, 0, -1, 0);
        ime.setActive(true, ImeInputMode.PASSWORD);
        ime.setMarkedText("b", 1, 0, -1, 0);
        assertEquals(List.of(ImeEventKind.START_COMPOSITION, ImeEventKind.UPDATE_PREEDIT, ImeEventKind.COMMIT,
                        ImeEventKind.START_COMPOSITION, ImeEventKind.UPDATE_PREEDIT, ImeEventKind.CANCEL),
                events.stream().map(ImeEvent::kind).toList());
        assertEquals(1, discards.size());
    }

    @Test
    void mapsLegacyAndModernSettingsAndShortcuts() {
        assertTrue(MacosVersion.parse("10.9.5").isAtLeast(10, 9));
        assertFalse(MacosVersion.parse("10.9.5").isAtLeast(10, 10));
        assertFalse(MacosVersion.parse("unknown").isAtLeast(10, 9));
        int accent = MacosAppearanceParser.argb(-1, 0.5, 2);
        var result = MacosAppearanceParser.parse("NSAppearanceNameHighContrastDarkAqua", false, true, accent);
        assertEquals(0xff0080ff, result.accentArgb());
        assertEquals(ColorScheme.DARK, result.colorScheme());
        assertTrue(result.highContrast());
        assertTrue(result.reducedMotion());
        assertEquals("\uf70f", MacosMenuShortcut.parse("Cmd+F12").key());
        assertEquals("\uf700", MacosMenuShortcut.parse("Control+Up").key());
        assertEquals(36, MacosKeymap.scanCode('\n'));
        assertEquals(0x300, MacosKeymap.key(55));
        assertEquals(0x7f, MacosKeymap.key(117));
        assertEquals(-1, MacosKeymap.scanCode(0));
        var key = MacosMenuShortcut.parse("Cmd+Shift+K");
        assertEquals("k", key.key());
        assertEquals(9, MacosKeymap.modifiers(key.modifiers()));
        assertEquals(HostScrollPhase.CANCELLED, MacosKeymap.scrollPhase(16 | 2));
    }
}
