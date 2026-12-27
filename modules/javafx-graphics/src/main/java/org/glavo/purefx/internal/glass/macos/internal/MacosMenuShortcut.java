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

package org.glavo.purefx.internal.glass.macos.internal;

import org.jetbrains.annotations.*;
import java.util.Locale;

/// AppKit key equivalent and NSEvent modifier mask.
@NotNullByDefault
public record MacosMenuShortcut(String key, long modifiers) {
    /// Treats the portable Ctrl accelerator as Command.
    public static MacosMenuShortcut parse(String shortcut) {
        String[] tokens = shortcut.toLowerCase(Locale.ROOT).split("[+]", -1);
        long mask = 0;
        for (int i = 0; i < tokens.length - 1; i++) {
            mask |= switch (tokens[i].strip()) {
                case "cmd", "command", "ctrl", "meta" -> 1L << 20;
                case "control" -> 1L << 18;
                case "alt", "option" -> 1L << 19;
                case "shift" -> 1L << 17;
                default -> 0;
            };
        }
        String key = tokens[tokens.length - 1].strip();
        key = switch (key) {
            case "enter", "return" -> "\r";
            case "escape", "esc" -> "\033";
            case "space" -> " ";
            case "plus" -> "+";
            case "up" -> "\uf700";
            case "down" -> "\uf701";
            case "left" -> "\uf702";
            case "right" -> "\uf703";
            case "tab" -> "\t";
            case "backspace" -> "\b";
            case "delete" -> "\177";
            default -> key.matches("f([1-9]|1[0-9]|2[0-4])")
                    ? Character.toString(0xf703 + Integer.parseInt(key.substring(1)))
                    : key.length() == 1 ? key : "";
        };
        return new MacosMenuShortcut(key, mask);
    }
}
