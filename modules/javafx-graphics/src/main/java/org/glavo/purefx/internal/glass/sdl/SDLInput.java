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

package org.glavo.purefx.internal.glass.sdl;

import org.glavo.purefx.internal.glass.DesktopKeymap;
import org.glavo.purefx.internal.glass.spi.ime.*;
import org.glavo.purefx.internal.glass.spi.surface.*;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.function.Consumer;

import static com.sun.glass.events.KeyEvent.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.sdl.SDL.*;

/// SDL3 events share a 16-byte header followed by the window ID.
final class SDLInput implements IMEInputCapability {
    private final MemorySegment window;
    private Consumer<IMEEvent> composition;
    private boolean active, composing;
    private int buttons;
    private float x, y;

    SDLInput(MemorySegment window) {
        this.window = window;
    }

    @Override
    public void setActive(boolean value, IMEInputMode mode) {
        active = value && mode != IMEInputMode.PASSWORD;
        if (!active && composing) {
            cancelComposition();
        }
    }

    @Override
    public void setListener(Consumer<IMEEvent> listener) {
        composition = listener;
    }

    @Override
    public void updateAnchor(IMEAnchor anchor) {
        var caret = anchor.caretLogical();
        try (Arena arena = Arena.ofConfined()) {
            var rect = arena.allocateFrom(JAVA_INT, Math.round(caret.x()), Math.round(caret.y()),
                    Math.max(1, Math.round(caret.width())), Math.max(1, Math.round(caret.height())));
            SDL_SetTextInputArea.call(window, rect, 0);
        }
    }

    @Override
    public void cancelComposition() {
        composing = false;
        SDL_ClearComposition.call(window);
    }

    private static int modifiers(int mods) {
        return ((mods & 3) != 0 ? 1 : 0) | ((mods & 0xc0) != 0 ? 2 : 0)
                | ((mods & 0x300) != 0 ? 4 : 0) | ((mods & 0xc00) != 0 ? 8 : 0);
    }

    private static int button(int number) {
        return switch (number) {
            case 1 -> 1;
            case 2 -> 4;
            case 3 -> 2;
            case 4 -> 8;
            case 5 -> 16;
            default -> 0;
        };
    }

    private static int buttonMask(int state) {
        return (state & 25) | ((state & 2) << 1) | ((state & 4) >> 1);
    }

    void dispatch(int type, MemorySegment event, SurfaceEventListener listener) {
        if (type == 0x300 || type == 0x301) {
            key(type, event, listener);
            return;
        }
        if (type == 0x302 || type == 0x303) {
            text(type, event, listener);
            return;
        }
        HostPointerAction action;
        int button = 0;
        float dx = 0, dy = 0;
        switch (type) {
            case 0x20c, 0x20d -> {
                action = type == 0x20c ? HostPointerAction.ENTER : HostPointerAction.LEAVE;
                if (action == HostPointerAction.ENTER) {
                    try (Arena arena = Arena.ofConfined()) {
                        var px = arena.allocate(JAVA_FLOAT);
                        var py = arena.allocate(JAVA_FLOAT);
                        buttons = buttonMask(SDL_GetMouseState.number(px, py));
                        x = px.get(JAVA_FLOAT, 0);
                        y = py.get(JAVA_FLOAT, 0);
                    }
                }
            }
            case 0x400 -> {
                action = HostPointerAction.MOVE;
                buttons = buttonMask(event.get(JAVA_INT, 24));
                x = event.get(JAVA_FLOAT, 28);
                y = event.get(JAVA_FLOAT, 32);
            }
            case 0x401, 0x402 -> {
                action = type == 0x401 ? HostPointerAction.DOWN : HostPointerAction.UP;
                button = button(event.get(JAVA_BYTE, 24));
                if (button == 0) {
                    return;
                }
                buttons = type == 0x401 ? buttons | button : buttons & ~button;
                x = event.get(JAVA_FLOAT, 28);
                y = event.get(JAVA_FLOAT, 32);
            }
            case 0x403 -> {
                action = HostPointerAction.SCROLL;
                float unit = event.get(JAVA_INT, 32) == 1 ? -48 : 48;
                dx = unit * event.get(JAVA_FLOAT, 24);
                dy = -unit * event.get(JAVA_FLOAT, 28);
                x = event.get(JAVA_FLOAT, 36);
                y = event.get(JAVA_FLOAT, 40);
            }
            default -> {
                return;
            }
        }
        listener.onPointerEvent(new HostPointerEvent(0, HostPointerKind.MOUSE, action, x, y, dx, dy, button,
                buttons, modifiers(SDL_GetModState.number()), System.nanoTime()));
    }

    private void key(int type, MemorySegment event, SurfaceEventListener listener) {
        int scan = event.get(JAVA_INT, 24);
        int code = keyCode(scan, event.get(JAVA_INT, 28));
        int mods = modifiers(event.get(JAVA_SHORT, 32));
        var action = type == 0x301 ? HostKeyAction.UP
                : event.get(JAVA_BYTE, 37) != 0 ? HostKeyAction.REPEAT : HostKeyAction.DOWN;
        // Printable characters arrive separately as UTF-8 text, after keyboard layout and IME processing.
        String control = switch (code) {
            case VK_ENTER -> "\r";
            case VK_TAB -> "\t";
            case VK_BACKSPACE -> "\b";
            case VK_ESCAPE -> "\u001b";
            case VK_DELETE -> "\u007f";
            default -> null;
        };
        listener.onKeyEvent(new HostKeyEvent(action, code, scan, control, mods, System.nanoTime()));
    }

    private void text(int type, MemorySegment event, SurfaceEventListener listener) {
        String text = string(event.get(ADDRESS, 24));
        if (type == 0x302) {
            if (active && composition != null) {
                composing = !text.isEmpty();
                int start = Math.max(0, event.get(JAVA_INT, 32));
                int length = Math.max(0, event.get(JAVA_INT, 36));
                int count = text.codePointCount(0, text.length());
                int from = text.offsetByCodePoints(0, Math.min(count, start));
                int to = text.offsetByCodePoints(0, (int) Math.min(count, (long) start + length));
                composition.accept(new IMEEvent(composing ? IMEEventKind.UPDATE_PREEDIT : IMEEventKind.CANCEL,
                        text, -1, -1, List.of(), from, to));
            }
        } else if (composing && composition != null) {
            composing = false;
            composition.accept(new IMEEvent(IMEEventKind.COMMIT, text, -1, -1, List.of(), text.length(), text.length()));
        } else if (!text.isEmpty()) {
            listener.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, 0, text,
                    modifiers(SDL_GetModState.number()), System.nanoTime()));
        }
    }

    private static int keyCode(int scan, int key) {
        if (scan >= 58 && scan <= 69) {
            return VK_F1 + scan - 58;
        }
        if (scan >= 104 && scan <= 115) {
            return VK_F13 + scan - 104;
        }
        if (scan >= 89 && scan <= 97) {
            return VK_NUMPAD1 + scan - 89;
        }
        return switch (scan) {
            case 40, 88 -> VK_ENTER;
            case 41 -> VK_ESCAPE;
            case 42 -> VK_BACKSPACE;
            case 43 -> VK_TAB;
            case 57 -> VK_CAPS_LOCK;
            case 70 -> VK_PRINTSCREEN;
            case 71 -> VK_SCROLL_LOCK;
            case 72 -> VK_PAUSE;
            case 73 -> VK_INSERT;
            case 74 -> VK_HOME;
            case 75 -> VK_PAGE_UP;
            case 76 -> VK_DELETE;
            case 77 -> VK_END;
            case 78 -> VK_PAGE_DOWN;
            case 79 -> VK_RIGHT;
            case 80 -> VK_LEFT;
            case 81 -> VK_DOWN;
            case 82 -> VK_UP;
            case 83 -> VK_NUM_LOCK;
            case 84 -> VK_DIVIDE;
            case 85 -> VK_MULTIPLY;
            case 86 -> VK_SUBTRACT;
            case 87 -> VK_ADD;
            case 98 -> VK_NUMPAD0;
            case 99 -> VK_DECIMAL;
            case 101 -> VK_CONTEXT_MENU;
            case 224, 228 -> VK_CONTROL;
            case 225, 229 -> VK_SHIFT;
            case 226 -> VK_ALT;
            case 230 -> VK_ALT_GRAPH;
            case 227, 231 -> com.sun.javafx.PlatformUtil.isMac() ? VK_COMMAND : VK_WINDOWS;
            default -> key > 0 && key <= Character.MAX_VALUE
                    ? DesktopKeymap.keyForChar((char) key, VK_UNDEFINED) : VK_UNDEFINED;
        };
    }
}
