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

import static com.sun.glass.events.KeyEvent.*;

/// Character shortcuts for hosts using US physical key codes.
public final class DesktopKeymap {
    private DesktopKeymap() {}

    public static int keyForChar(char c, int hint) {
        if (hint >= VK_NUMPAD0 && hint <= VK_NUMPAD9 && c == '0' + hint - VK_NUMPAD0)
            return hint;
        if (c >= 'a' && c <= 'z')
            return c - 'a' + 'A';
        if (c >= 'A' && c <= 'Z' || c >= '0' && c <= '9')
            return c;
        if (c == '*' && hint == VK_MULTIPLY)
            return hint;
        int shifted = ")!@#$%^&*(".indexOf(c);
        if (shifted >= 0)
            return VK_0 + shifted;
        return switch (c) {
            case '\b', '\t', '\n', ' ', 0x1b, 0x7f -> c;
            case '\r' -> VK_ENTER;
            case '+', '=' -> c == '+' && (hint == VK_ADD || hint == VK_PLUS) ? hint : VK_EQUALS;
            case '-', '_' -> c == '-' && hint == VK_SUBTRACT ? hint : VK_MINUS;
            case '/', '?' -> c == '/' && hint == VK_DIVIDE ? hint : VK_SLASH;
            case '.', '>' -> c == '.' && hint == VK_DECIMAL ? hint : VK_PERIOD;
            case ',', '<' -> VK_COMMA;
            case ';', ':' -> VK_SEMICOLON;
            case '\'', '"' -> VK_QUOTE;
            case '[', '{' -> VK_OPEN_BRACKET;
            case ']', '}' -> VK_CLOSE_BRACKET;
            case '\\', '|' -> VK_BACK_SLASH;
            case '`', '~' -> VK_BACK_QUOTE;
            default -> VK_UNDEFINED;
        };
    }
}
