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

package org.glavo.purefx.internal.glass.web;

import org.glavo.purefx.internal.glass.spi.ime.IMEEventKind;
import org.glavo.purefx.internal.glass.spi.surface.*;

import java.util.Map;

final class WebInput {
    private WebInput() {}

    static int integer(Map<String, Object> event, String name) {
        return ((Number) event.getOrDefault(name, 0)).intValue();
    }

    static float number(Map<String, Object> event, String name) {
        float value = ((Number) event.getOrDefault(name, 0)).floatValue();
        if (!Float.isFinite(value))
            throw new IllegalArgumentException("Invalid coordinate");
        return value;
    }

    static void handle(WebWindowSurface window, String type, Map<String, Object> event) {
        int mods = integer(event, "mods") & 15;
        float x = number(event, "x"), y = number(event, "y");
        switch (type) {
            case "close" -> window.listener.onCloseRequested();
            case "bounds" -> window.drag(x, y, number(event, "width"), number(event, "height"));
            case "focus" -> window.requestFocus();
            case "pointer" -> {
                var action = HostPointerAction.valueOf((String) event.get("action"));
                if (action == HostPointerAction.DOWN)
                    window.requestFocus();
                if (window.acceptsInput())
                    window.listener.onPointerEvent(new HostPointerEvent(integer(event, "pointer"),
                            HostPointerKind.valueOf((String) event.get("kind")), action, x, y,
                            number(event, "dx"), number(event, "dy"), integer(event, "button"),
                            integer(event, "buttons") & 31, mods, System.nanoTime()));
            }
            case "ime" -> window.editor.compose(IMEEventKind.valueOf((String) event.get("action")),
                    (String) event.getOrDefault("text", ""));
            case "drop" -> window.host.dialogs.drop(window, x, y, mods);
            case "aria" -> window.accessibility.act(integer(event, "node"), Boolean.TRUE.equals(event.get("focus")));
            case "paste" -> {
                if (window == window.host.focused)
                    window.host.clipboard.paste(event);
            }
            case "key" -> {
                if (window == window.host.focused)
                    window.listener.onKeyEvent(new HostKeyEvent(HostKeyAction.valueOf((String) event.get("action")),
                            integer(event, "key"), 0, (String) event.get("text"), mods, System.nanoTime()));
            }
        }
    }
}
