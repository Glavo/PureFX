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

import javafx.scene.input.KeyCode;
import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.glass.DesktopKeymap;
import org.glavo.purefx.internal.glass.win32.internal.WindowInput;
import org.glavo.purefx.internal.glass.xdg.internal.XDGKeymap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DesktopKeymapTest {
    @Test
    void characterShortcutsRejectUnrelatedKeys() {
        int q = KeyCode.Q.getCode();
        assertEquals(q, DesktopKeymap.keyForChar('q', q));
        assertEquals(KeyCode.SLASH.getCode(), DesktopKeymap.keyForChar('/', q));
        assertEquals(KeyCode.SEMICOLON.getCode(), DesktopKeymap.keyForChar(';', q));
        assertEquals(KeyCode.EQUALS.getCode(), DesktopKeymap.keyForChar('+', q));
        assertEquals(KeyCode.QUOTE.getCode(), DesktopKeymap.keyForChar('\'', q));
        assertEquals(KeyCode.UNDEFINED.getCode(), DesktopKeymap.keyForChar('\u2603', q));
        assertEquals(KeyCode.ADD.getCode(), DesktopKeymap.keyForChar('+', KeyCode.ADD.getCode()));
        assertEquals(KeyCode.NUMPAD4.getCode(), DesktopKeymap.keyForChar('4', KeyCode.NUMPAD4.getCode()));
        assertEquals(KeyCode.DIGIT4.getCode(), DesktopKeymap.keyForChar('4', KeyCode.NUMPAD3.getCode()));
    }

    @Test
    void punctuationDoesNotAliasNavigationKeys() {
        assertEquals(KeyCode.MINUS.getCode(), XDGKeymap.x11Key(20, '-', 0, true).virtualKeyCode());
        assertEquals(KeyCode.PERIOD.getCode(), XDGKeymap.x11Key(60, '.', 0, true).virtualKeyCode());
        assertEquals(KeyCode.SLASH.getCode(), XDGKeymap.x11Key(61, 0, 1, true).virtualKeyCode());
        assertEquals(KeyCode.OPEN_BRACKET.getCode(), XDGKeymap.x11Key(34, '{', 1, true).virtualKeyCode());
        assertEquals(KeyCode.DELETE.getCode(), XDGKeymap.x11Key(119, 0xffff, 0, true).virtualKeyCode());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsUsesTheLayoutInsteadOfEchoingTheHint() {
        assumeTrue(WindowsABI.isSupported());
        for (char c : new char[] {'/', ';', '+', '\u2603'}) {
            assertEquals(WindowInput.keyForChar(c, KeyCode.Q.getCode()),
                    WindowInput.keyForChar(c, KeyCode.A.getCode()));
        }
        assertEquals(KeyCode.SPACE.getCode(), WindowInput.keyForChar(' ', KeyCode.Q.getCode()));
        assertEquals(KeyCode.DELETE.getCode(), WindowInput.keyForChar((char) 127, 0));
    }
}
