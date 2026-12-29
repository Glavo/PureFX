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

package org.glavo.purefx.internal.glass.win32.internal;

import com.sun.glass.ui.Application;
import com.sun.glass.ui.GlassRobot;
import com.sun.glass.ui.Screen;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.paint.Color;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.win32.internal.Call.*;

/// Produces physical input and reads the visible desktop on the Glass event thread.
public final class Win32Robot extends GlassRobot {
    private static final int INPUT_SIZE = Win32ABI.CURRENT.ptrSize == 8 ? 40 : 28;
    private static final int INPUT_OFFSET = Win32ABI.CURRENT.ptrSize;

    @Override
    public void create() {
        Application.checkEventThread();
    }

    @Override
    public void destroy() {}

    @Override
    public void keyPress(KeyCode keyCode) {
        key(keyCode, true);
    }

    @Override
    public void keyRelease(KeyCode keyCode) {
        key(keyCode, false);
    }

    private static void key(KeyCode code, boolean down) {
        Application.checkEventThread();
        int vk = virtualKey(code);
        boolean extended = switch (code) {
            case WINDOWS, CONTEXT_MENU, INSERT, DELETE, PAGE_UP, PAGE_DOWN, HOME, END,
                    UP, DOWN, LEFT, RIGHT, DIVIDE, NUM_LOCK, PRINTSCREEN ->
                true;
            default -> false;
        };
        try (var temp = Arena.ofConfined()) {
            var input = temp.allocate(INPUT_SIZE, INPUT_OFFSET);
            input.set(JAVA_INT, 0, 1);
            input.set(JAVA_SHORT, INPUT_OFFSET, (short) vk);
            input.set(JAVA_INT, INPUT_OFFSET + 4, (down ? 0 : 2) | (extended ? 1 : 0));
            SendInput.check(1, input, INPUT_SIZE);
        }
    }

    public static int virtualKey(KeyCode code) {
        return switch (code) {
            case ENTER -> 0x0d;
            case PRINTSCREEN -> 0x2c;
            case INSERT -> 0x2d;
            case DELETE -> 0x2e;
            case HELP -> 0x2f;
            case WINDOWS, META -> 0x5b;
            case CONTEXT_MENU -> 0x5d;
            case SEMICOLON -> 0xba;
            case EQUALS -> 0xbb;
            case COMMA -> 0xbc;
            case MINUS -> 0xbd;
            case PERIOD -> 0xbe;
            case SLASH -> 0xbf;
            case OPEN_BRACKET -> 0xdb;
            case BACK_SLASH -> 0xdc;
            case CLOSE_BRACKET -> 0xdd;
            default -> {
                int vk = code.getCode();
                if (vk >= 0xf000 && vk <= 0xf00b)
                    yield vk - 0xf000 + 0x7c;
                if (vk <= 0 || vk >= 255 || WindowInput.glassKey(vk) != vk) {
                    throw new IllegalArgumentException("Unsupported key: " + code);
                }
                yield vk;
            }
        };
    }

    private static Screen screen(double x, double y) {
        for (var screen : Screen.getScreens()) {
            if (x >= screen.getX() && x < screen.getX() + screen.getWidth()
                    && y >= screen.getY() && y < screen.getY() + screen.getHeight())
                return screen;
        }
        return Screen.getMainScreen();
    }

    @Override
    public double getMouseX() {
        return pointer(true);
    }

    @Override
    public double getMouseY() {
        return pointer(false);
    }

    private static double pointer(boolean horizontal) {
        Application.checkEventThread();
        try (var temp = Arena.ofConfined()) {
            var point = temp.allocate(8, 4);
            GetCursorPos.exactCheck(point);
            int x = point.get(JAVA_INT, 0);
            int y = point.get(JAVA_INT, 4);
            for (var screen : Screen.getScreens()) {
                if (screen.containsPlatformCoords(x, y)) {
                    return horizontal ? screen.fromPlatformX(x) : screen.fromPlatformY(y);
                }
            }
            return horizontal ? x : y;
        }
    }

    @Override
    public void mouseMove(double x, double y) {
        Application.checkEventThread();
        var screen = screen(x, y);
        SetCursorPos.check(screen.toPlatformX((float) x), screen.toPlatformY((float) y));
    }

    @Override
    public void mousePress(MouseButton... buttons) {
        buttons(true, buttons);
    }

    @Override
    public void mouseRelease(MouseButton... buttons) {
        buttons(false, buttons);
    }

    @Override
    public void mouseWheel(int amount) {
        Application.checkEventThread();
        mouse(0x800, -120 * amount);
    }

    private static void buttons(boolean down, MouseButton[] buttons) {
        Application.checkEventThread();
        for (var button : buttons) {
            int flag = switch (button) {
                case PRIMARY -> 2;
                case SECONDARY -> 8;
                case MIDDLE -> 32;
                case BACK, FORWARD -> 128;
                default -> throw new IllegalArgumentException("Unsupported button: " + button);
            };
            mouse(down ? flag : flag << 1, button == MouseButton.BACK ? 1 : button == MouseButton.FORWARD ? 2 : 0);
        }
    }

    private static void mouse(int flags, int data) {
        try (var temp = Arena.ofConfined()) {
            var input = temp.allocate(INPUT_SIZE, INPUT_OFFSET);
            input.set(JAVA_INT, INPUT_OFFSET + 8, data);
            input.set(JAVA_INT, INPUT_OFFSET + 12, flags);
            SendInput.check(1, input, INPUT_SIZE);
        }
    }

    @Override
    public Color getPixelColor(double x, double y) {
        Application.checkEventThread();
        var screen = screen(x, y);
        int[] pixel = new int[1];
        getScreenCapture(screen.toPlatformX((float) x), screen.toPlatformY((float) y), 1, 1, pixel, false);
        return Color.rgb(pixel[0] >>> 16 & 255, pixel[0] >>> 8 & 255, pixel[0] & 255);
    }

    @Override
    public void getScreenCapture(int x, int y, int width, int height, int[] data, boolean scaleToFit) {
        Application.checkEventThread();
        int count = Math.multiplyExact(width, height);
        if (width <= 0 || height <= 0 || count > data.length)
            throw new IllegalArgumentException("Invalid capture dimensions");
        try (var frame = Win32ScreenCapture.capture(new IntRect(x, y, width, height), 1f)) {
            if (frame == null)
                throw new IllegalStateException("Desktop capture failed");
            MemorySegment.copy(frame.pixels(), JAVA_INT, 0, data, 0, count);
        }
    }
}
