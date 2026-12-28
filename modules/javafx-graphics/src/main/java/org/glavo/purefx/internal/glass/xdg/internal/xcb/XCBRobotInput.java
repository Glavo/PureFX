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

package org.glavo.purefx.internal.glass.xdg.internal.xcb;

import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import org.glavo.purefx.internal.glass.DesktopRobotInput;
import org.glavo.purefx.internal.glass.xdg.internal.XDGCall;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Map;

/// XTEST uses core keycodes, button numbers and root-relative pixel coordinates.
@SuppressWarnings("restricted")
final class XCBRobotInput implements DesktopRobotInput {
    private final XCBHost host;
    private final XCBAPI api;
    private final XDGCall test;

    XCBRobotInput(XCBHost host) {
        this.host = host;
        api = host.api;
        test = XDGCall.loadAny(api.arena, List.of("libxcb-xtest.so.0", "libxcb-xtest.so"),
                Map.of("xcb_test_fake_input_checked", "ipbbiissb"));
        var key = test.find("xcb_test_id");
        if (key == null)
            throw new UnsupportedOperationException("Missing XTEST extension");
        var info = api.x.p("xcb_get_extension_data", api.connection, key);
        if (info.equals(MemorySegment.NULL) || XCBAPI.u8(info.reinterpret(32), 8) == 0)
            throw new UnsupportedOperationException("XTEST unavailable on display");
    }

    private void send(int type, int detail, int x, int y) {
        // Give consecutive button transitions distinct server timestamps for passive WM grabs.
        int delay = type == 4 || type == 5 ? 1 : 0;
        int cookie = test.i("xcb_test_fake_input_checked", api.connection, type, detail, delay, api.root, x, y, 0);
        var error = api.x.p("xcb_request_check", api.connection, cookie);
        if (!error.equals(MemorySegment.NULL)) {
            api.free(error);
            throw new IllegalStateException("XTEST rejected input");
        }
    }

    @Override
    public void key(KeyCode key, boolean down) {
        int symbol = switch (key) {
            case ALT -> 0xffe9;
            case CONTROL -> 0xffe3;
            case SHIFT -> 0xffe1;
            case META, WINDOWS -> 0xffeb;
            case BACK_SPACE -> 0xff08;
            case TAB -> 0xff09;
            case ENTER -> 0xff0d;
            case ESCAPE -> 0xff1b;
            case HOME -> 0xff50;
            case LEFT -> 0xff51;
            case UP -> 0xff52;
            case RIGHT -> 0xff53;
            case DOWN -> 0xff54;
            case PAGE_UP -> 0xff55;
            case PAGE_DOWN -> 0xff56;
            case END -> 0xff57;
            case INSERT -> 0xff63;
            case DELETE -> 0xffff;
            default -> key.isFunctionKey() ? 0xffbe + key.getCode() - KeyCode.F1.getCode()
                    : Character.toLowerCase(key.getCode());
        };
        for (int code = api.minKeycode; code <= api.maxKeycode; code++) {
            if (host.symbol(code, 0) == symbol) {
                send(down ? 2 : 3, code, 0, 0);
                return;
            }
        }
        throw new IllegalArgumentException("Unmapped key " + key);
    }

    @Override
    public void button(MouseButton button, boolean down) {
        send(down ? 4 : 5, switch (button) {
            case PRIMARY -> 1;
            case MIDDLE -> 2;
            case SECONDARY -> 3;
            case BACK -> 8;
            case FORWARD -> 9;
            default -> throw new IllegalArgumentException("Unsupported button " + button);
        }, 0, 0);
    }

    @Override
    public void move(double x, double y) {
        send(6, 0, (int) Math.round(x * host.scale), (int) Math.round(y * host.scale));
    }

    @Override
    public void wheel(int steps) {
        int button = steps < 0 ? 4 : 5;
        for (long n = Math.abs((long) steps); n > 0; n--) {
            send(4, button, 0, 0);
            send(5, button, 0, 0);
        }
    }

    private double coordinate(int offset) {
        var reply = api.reply("query_pointer", api.request("query_pointer", api.root));
        try {
            return reply.get(ValueLayout.JAVA_SHORT, offset) / host.scale;
        } finally {
            api.free(reply);
        }
    }

    @Override
    public double x() {
        return coordinate(16);
    }

    @Override
    public double y() {
        return coordinate(18);
    }
}
