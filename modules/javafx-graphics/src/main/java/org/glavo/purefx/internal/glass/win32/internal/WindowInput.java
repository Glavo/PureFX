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

import com.sun.glass.events.KeyEvent;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import javafx.scene.input.KeyCode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static java.lang.foreign.ValueLayout.*;

/// Per-window mouse tracking and UTF-16 keyboard translation.
@NotNullByDefault
public final class WindowInput {
    /// Target client area.
    private final Win32Surface window;

    /// Outstanding TrackMouseEvent request.
    private boolean tracking;

    /// MK_LBUTTON, MK_RBUTTON, MK_MBUTTON, MK_XBUTTON1 and MK_XBUTTON2 in mouse wParam.
    private static final int MOUSE_BUTTONS = 0x73;

    /// Buttons currently held during capture.
    private int buttons;

    /// Last logical mouse abscissa for leave and cancel events.
    private float x;

    /// Last logical mouse ordinate for leave and cancel events.
    private float y;

    /// Buffered high surrogate from WM_CHAR.
    private char high;

    /// Maintains state for one HWND.
    WindowInput(Win32Surface window) {
        this.window = window;
    }

    /// Returns whether a message was consumed.
    boolean dispatch(int message, long wParam, long lParam, SurfaceEventListener listener) {
        switch (message) {
            case 0x0100, 0x0101, 0x0104, 0x0105 -> {
                // Forward Alt combinations and F10/sys-key releases except OS-owned Alt shortcuts.
                int mask = modifiers();
                if (message >= 0x0104) {
                    boolean isSysUp = message == 0x0105;
                    boolean isF10 = wParam == 0x79;
                    boolean osOwned = (mask & 4) != 0 && (wParam == 0x73 || wParam == 0x20
                            || wParam == 0x09 || wParam == 0x1B);
                    if (osOwned || (!isSysUp && !isF10 && (mask & 4) == 0))
                        return false;
                }
                var action = (message & 1) != 0 ? HostKeyAction.UP
                        : (lParam & 0x40000000L) != 0 ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
                listener.onKeyEvent(new HostKeyEvent(action, glassKey((int) wParam), (int) (lParam >>> 16) & 0x1ff,
                        null, mask, System.nanoTime()));
            }
            case 0x0240 -> {
                if (!GetTouchInputInfo.available() || !CloseTouchInputHandle.available())
                    return false;
                touch((int) wParam & 0xffff, MemorySegment.ofAddress(lParam), listener);
            }
            case 0x0106 -> {
                // TranslateMessage posts WM_SYSCHAR with KF_ALTDOWN set; keep Alt+Space for system menu.
                return (lParam & 0x20000000L) != 0 && wParam != 0x20;
            }
            case 0x0102 -> character((char) wParam, (int) (lParam >>> 16) & 0x1ff, listener);
            case 0x0200, 0x0201, 0x0202, 0x0204, 0x0205, 0x0207, 0x0208, 0x020A, 0x020B, 0x020C, 0x020E ->
                mouse(message, wParam, lParam, listener);
            case 0x02A3 -> {
                tracking = false;
                emit(HostPointerAction.LEAVE, 0, 0, 0, listener);
            }
            case 0x0215 -> { // WM_CAPTURECHANGED
                if (buttons != 0) {
                    buttons = 0;
                    emit(HostPointerAction.CANCEL, 0, 0, 0, listener);
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /// Windows encodes touch coordinates in hundredths of screen pixels.
    private void touch(int count, MemorySegment handle, SurfaceEventListener listener) {
        int stride = Win32ABI.CURRENT.ptrSize == 8 ? 48 : 40;
        try (var temp = Arena.ofConfined()) {
            var contacts = temp.allocate((long) count * stride, Win32ABI.CURRENT.ptrSize);
            if (GetTouchInputInfo.number(handle, count, contacts, stride) == 0)
                return;
            var origin = temp.allocate(8, 4);
            ClientToScreen.exactCheck(window.hwnd, origin);
            float scale = window.metrics().scaleFactor();
            for (int i = 0; i < count; i++) {
                var contact = contacts.asSlice((long) i * stride);
                int id = contact.get(JAVA_INT, 8 + Win32ABI.CURRENT.ptrSize);
                int flags = contact.get(JAVA_INT, 12 + Win32ABI.CURRENT.ptrSize);
                var action = (flags & 2) != 0 ? HostPointerAction.DOWN
                        : (flags & 4) != 0 ? HostPointerAction.UP : HostPointerAction.MOVE;
                float x = (contact.get(JAVA_INT, 0) / 100f - origin.get(JAVA_INT, 0)) / scale;
                float y = (contact.get(JAVA_INT, 4) / 100f - origin.get(JAVA_INT, 4)) / scale;
                listener.onPointerEvent(new HostPointerEvent(id, HostPointerKind.TOUCH, action, x, y, 0, 0,
                        action == HostPointerAction.MOVE ? 0 : 1, action == HostPointerAction.UP ? 0 : 1,
                        modifiers(), System.nanoTime()));
            }
        } finally {
            CloseTouchInputHandle.number(handle);
        }
    }

    public static int keyLockState(int keyCode) {
        return switch (keyCode) {
            case KeyEvent.VK_CAPS_LOCK, KeyEvent.VK_NUM_LOCK -> GetKeyState.number(keyCode) & 1;
            default -> KeyEvent.KEY_LOCK_UNKNOWN;
        };
    }

    /// Resolves against the same keyboard layout and virtual keys as WM_KEYDOWN.
    public static int keyForChar(char c, int hint) {
        if (c == 0x7f)
            return KeyCode.DELETE.getCode();
        if (hint >= KeyCode.NUMPAD0.getCode() && hint <= KeyCode.DIVIDE.getCode()
                && c != 0 && MapVirtualKeyW.number(hint, 2) == c)
            return hint;
        int vk = VkKeyScanW.number((short) c) & 0xff;
        return vk == 0xff || vk == 0 ? KeyCode.UNDEFINED.getCode() : glassKey(vk);
    }

    /// Most Glass codes coincide with Windows virtual keys, except punctuation and navigation.
    public static int glassKey(int vk) {
        if (vk >= 0x7c && vk <= 0x87)
            return KeyCode.F13.getCode() + vk - 0x7c;
        return switch (vk) {
            case 0x0d -> KeyCode.ENTER.getCode();
            case 0x2c -> KeyCode.PRINTSCREEN.getCode();
            case 0x2d -> KeyCode.INSERT.getCode();
            case 0x2e -> KeyCode.DELETE.getCode();
            case 0x2f -> KeyCode.HELP.getCode();
            case 0x5b, 0x5c -> KeyCode.WINDOWS.getCode();
            case 0x5d -> KeyCode.CONTEXT_MENU.getCode();
            case 0xba -> KeyCode.SEMICOLON.getCode();
            case 0xbb -> KeyCode.EQUALS.getCode();
            case 0xbc -> KeyCode.COMMA.getCode();
            case 0xbd -> KeyCode.MINUS.getCode();
            case 0xbe -> KeyCode.PERIOD.getCode();
            case 0xbf -> KeyCode.SLASH.getCode();
            case 0xdb -> KeyCode.OPEN_BRACKET.getCode();
            case 0xdc -> KeyCode.BACK_SLASH.getCode();
            case 0xdd -> KeyCode.CLOSE_BRACKET.getCode();
            default -> vk;
        };
    }

    /// Delivers printable text once per scalar, preserving supplementary characters.
    private void character(char ch, int scanCode, SurfaceEventListener listener) {
        if (Character.isHighSurrogate(ch)) {
            high = ch;
            return;
        }
        char first = high;
        high = 0;
        if (Character.isISOControl(ch) || Character.isLowSurrogate(ch) && first == 0)
            return;
        String text = Character.isLowSurrogate(ch) ? new String(new char[] { first, ch }) : String.valueOf(ch);
        // AltGr may be reported as Ctrl+Alt, but WM_CHAR already contains committed printable text.
        int mask = modifiers();
        if ((mask & 6) == 6)
            mask &= ~6;
        listener.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, scanCode, text, mask, System.nanoTime()));
    }

    /// Converts signed client or wheel screen coordinates to device-independent units.
    private void mouse(int message, long wParam, long lParam, SurfaceEventListener listener) {
        int px = (short) lParam;
        int py = (short) (lParam >>> 16);
        if (message == 0x020A || message == 0x020E) {
            try (var temp = Arena.ofConfined()) {
                var point = temp.allocate(8, 4);
                point.set(JAVA_INT, 0, px);
                point.set(JAVA_INT, 4, py);
                ScreenToClient.exactCheck(window.hwnd, point);
                px = point.get(JAVA_INT, 0);
                py = point.get(JAVA_INT, 4);
            }
        }
        x = px / window.metrics().scaleFactor();
        y = py / window.metrics().scaleFactor();
        int button = switch (message) {
            case 0x0201, 0x0202 -> 1;
            case 0x0204, 0x0205 -> 2;
            case 0x0207, 0x0208 -> 3;
            case 0x020B, 0x020C -> ((short) (wParam >>> 16)) == 1 ? 4 : 5;
            default -> 0;
        };
        int buttonBit = button > 0 ? 1 << (button - 1) : 0;
        switch (message) {
            case 0x0200 -> {
                // Recover if a modal loop consumed the release. Ignore MK_SHIFT and MK_CONTROL.
                if (buttons != 0 && (wParam & MOUSE_BUTTONS) == 0)
                    cancel(listener);
                if (!tracking) {
                    try (var temp = Arena.ofConfined()) {
                        var request = temp.allocate(Win32ABI.CURRENT.track);
                        request.set(JAVA_INT, 0, (int) request.byteSize());
                        request.set(JAVA_INT, 4, 2);
                        request.set(ADDRESS, 8, window.hwnd);
                        tracking = TrackMouseEvent.number(request) != 0;
                    }
                    emit(HostPointerAction.ENTER, 0, 0, 0, listener);
                }
                emit(HostPointerAction.MOVE, 0, 0, 0, listener);
            }
            case 0x0201, 0x0204, 0x0207, 0x020B -> {
                buttons |= buttonBit;
                if (IsWindowVisible.number(window.hwnd) != 0)
                    SetCapture.pointer(window.hwnd);
                try {
                    emit(HostPointerAction.DOWN, buttonBit, 0, 0, listener);
                } catch (RuntimeException | Error failure) {
                    cancel(listener);
                    throw failure;
                }
            }
            case 0x0202, 0x0205, 0x0208, 0x020C -> {
                boolean held = buttons != 0;
                // A previous UP may have been consumed outside our window procedure.
                buttons = (wParam & MOUSE_BUTTONS) == 0 ? 0 : buttons & ~buttonBit;
                // Release before activation can start rendering or enter a nested message loop.
                if (held && buttons == 0)
                    releaseCapture();
                emit(HostPointerAction.UP, buttonBit, 0, 0, listener);
            }
            case 0x020A, 0x020E ->
                listener.onPointerEvent(wheel(message == 0x020E, wParam, x, y, buttons, modifiers()));
            default -> throw new IllegalArgumentException("Unexpected mouse message");
        }
    }

    /// Converts the signed wheel high word, preserving fractions of a 120-unit detent.
    public static HostPointerEvent wheel(boolean horizontal, long wParam, float x, float y, int buttons,
            int modifiers) {
        short raw = (short) (wParam >>> 16);
        boolean precise = raw % 120 != 0;
        float delta = raw / 120f * 48f;
        return new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.SCROLL,
                x, y, horizontal ? delta : 0, horizontal ? 0 : -delta, 0, buttons, modifiers, System.nanoTime(),
                precise ? HostScrollSource.TRACKPAD : HostScrollSource.WHEEL, HostScrollPhase.NONE, precise, false);
    }

    /// Ends an interrupted gesture without releasing another window's capture.
    void cancel(@Nullable SurfaceEventListener listener) {
        if (buttons == 0)
            return;
        // ReleaseCapture synchronously sends WM_CAPTURECHANGED.
        buttons = 0;
        releaseCapture();
        if (listener != null) {
            try {
                emit(HostPointerAction.CANCEL, 0, 0, 0, listener);
            } catch (RuntimeException | Error failure) {
                window.loop.report(failure);
            }
        }
    }

    /// Only the capturing HWND may finish this drag.
    private void releaseCapture() {
        if (GetCapture.pointer().address() == window.hwnd.address())
            ReleaseCapture.number();
    }

    /// Emits one logical mouse transition.
    private void emit(HostPointerAction action, int button, float dx, float dy, SurfaceEventListener listener) {
        listener.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y, dx, dy,
                button, buttons, modifiers(), System.nanoTime()));
    }

    /// Reads queue-synchronized shift, control, alternate and Windows modifiers.
    int modifiers() {
        // Hidden windows receive synthetic input independently of the foreground keyboard.
        if (IsWindowVisible.number(window.hwnd) == 0)
            return 0;
        return (GetKeyState.number(0x10) < 0 ? 1 : 0) | (GetKeyState.number(0x11) < 0 ? 2 : 0)
                | (GetKeyState.number(0x12) < 0 ? 4 : 0)
                | (GetKeyState.number(0x5B) < 0 || GetKeyState.number(0x5C) < 0 ? 8 : 0);
    }
}
