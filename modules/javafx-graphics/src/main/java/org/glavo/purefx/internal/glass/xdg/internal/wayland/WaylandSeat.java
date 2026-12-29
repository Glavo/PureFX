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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandHost.*;
import static org.glavo.purefx.internal.glass.spi.surface.HostPointerAction.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Pointer, keyboard and touch streams on the default seat.
@NotNullByDefault
final class WaylandSeat implements AutoCloseable {
    /// Native display.
    private final WaylandHost host;

    /// Keyboard layout and modifier state.
    final XDGKeyboard keyboard = new XDGKeyboard();

    /// Pointer proxy.
    private MemorySegment pointer = NULL;

    /// Frames are available since wl_pointer version five.
    private int pointerVersion;

    /// Axes belonging to the current pointer frame.
    private final WaylandScrollFrame scroll = new WaylandScrollFrame();

    /// Keyboard proxy.
    private MemorySegment keys = NULL;

    /// Touch proxy.
    private MemorySegment touch = NULL;

    /// Cursor theme extension.
    private MemorySegment shape = NULL;
    private @Nullable WaylandCursorTheme theme;
    private boolean themeUnavailable;

    /// Last pointer focus and keyboard focus.
    private @Nullable WaylandSurface hover, focus;

    /// Last pointer location.
    private float x, y;
    final WaylandPointerGrab<WaylandSurface> grab = new WaylandPointerGrab<>();
    private int enter;

    /// Most recent user interaction serial.
    int serial;

    void moveWindow(WaylandWindowSurface window) {
        if (hover == window && grab.beginMove(window)) {
            host.request(window.role, 5, host.global("wl_seat"), grab.serial());
        }
    }

    /// One contact per touch id.
    private final Map<Integer, Contact> contacts = new HashMap<>();

    /// Last touch location and target.
    @NotNullByDefault
    private record Contact(WaylandSurface surface, float x, float y) {}

    /// Listens for advertised seat capabilities.
    WaylandSeat(WaylandHost host) {
        this.host = host;
        var seat = host.global("wl_seat");
        if (seat.address() != 0)
            host.listen(seat, (op, a) -> {
                if (op != 0)
                    return;
                int mask = number(a, 0);
                if ((mask & 1) != 0 && pointer.address() == 0) {
                    pointer = host.create(seat, 0, "wl_pointer");
                    pointerVersion = host.version(pointer);
                    host.listen(pointer, this::pointer);
                    var manager = host.global("wp_cursor_shape_manager_v1");
                    if (manager.address() != 0)
                        shape = host.create(manager, 1, "wp_cursor_shape_device_v1", pointer);
                }
                if ((mask & 2) != 0 && keys.address() == 0) {
                    keys = host.create(seat, 1, "wl_keyboard");
                    host.listen(keys, this::keyboard);
                }
                if ((mask & 4) != 0 && touch.address() == 0) {
                    touch = host.create(seat, 2, "wl_touch");
                    host.listen(touch, this::touch);
                }
                if (host.version(seat) < 3)
                    return;
                if ((mask & 1) == 0 && pointer.address() != 0) {
                    host.destroy(shape, 0);
                    host.destroy(pointer, 1);
                    pointer = shape = NULL;
                    scroll.reset();
                    hover = null;
                    grab.reset();
                }
                if ((mask & 2) == 0 && keys.address() != 0) {
                    host.destroy(keys, 0);
                    keys = NULL;
                    keyboard.clearModifiers();
                    focus = null;
                }
                if ((mask & 4) == 0 && touch.address() != 0) {
                    host.destroy(touch, 0);
                    touch = NULL;
                    contacts.clear();
                }
            });
    }

    /// A destroyed surface may never receive leave or release events.
    void surfaceClosed(WaylandSurface surface) {
        if (hover == surface) {
            hover = null;
            scroll.reset();
            grab.leave();
        }
        if (grab.origin() == surface)
            grab.reset();
        if (focus == surface) {
            focus = null;
            keyboard.clearModifiers();
        }
        contacts.values().removeIf(contact -> contact.surface() == surface);
    }

    /// Only the serial of the most recent pointer enter authorizes cursor changes.
    void cursor(WaylandSurface target, CursorShape cursor) {
        if (target != hover || pointer.address() == 0)
            return;
        if (cursor == CursorShape.NONE)
            host.request(pointer, 0, enter, NULL, 0, 0);
        else if (shape.address() != 0)
            host.request(shape, 1, enter, XDGCursorMapper.wayland(cursor));
        else if (!themeUnavailable) {
            try {
                if (theme == null)
                    theme = new WaylandCursorTheme(host);
                theme.apply(pointer, enter, cursor);
            } catch (IllegalArgumentException | UnsupportedOperationException | LinkageError unavailable) {
                themeUnavailable = true;
            }
        }
    }

    /// Converts 24.8 fixed-point coordinates to logical pixels.
    private static float fixed(MemorySegment args, int n) {
        return number(args, n) / 256f;
    }

    /// Dispatches pointer focus, motion, buttons and continuous axes.
    private void pointer(int op, MemorySegment a) {
        if (op == 0) {
            scroll.reset();
            enter = number(a, 0);
            hover = host.surfaces.get(object(a, 1).address());
            x = fixed(a, 2);
            y = fixed(a, 3);
            if (hover != null)
                cursor(hover, hover.cursor());
        }
        var target = hover;
        if (target == null || target.isClosed())
            return;
        int button = 0;
        HostPointerAction action;
        switch (op) {
            case 0 -> action = ENTER;
            case 1 -> {
                if (grab.leave()) {
                    target.events().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, CANCEL,
                            x, y - target.decorationHeight(), 0, 0, 1, 0, keyboard.modifiers(), System.nanoTime()));
                }
                action = LEAVE;
            }
            case 2 -> {
                x = fixed(a, 1);
                y = fixed(a, 2);
                grab.motion(target);
                action = MOVE;
            }
            case 3 -> {
                serial = number(a, 0);
                button = XDGKeymap.evdevButton(number(a, 2));
                action = number(a, 3) == 1 ? DOWN : UP;
                if (action == DOWN && target instanceof WaylandWindowSurface w && w.caption(serial, x, y, button))
                    return;
                if (action == DOWN)
                    grab.press(target, button, serial);
                else
                    grab.release(button);
            }
            case 4 -> {
                scroll.axis(number(a, 1), fixed(a, 2));
                if (pointerVersion < 5)
                    flushScroll();
                return;
            }
            case 5 -> {
                flushScroll();
                return;
            }
            case 6 -> {
                scroll.source(number(a, 0));
                return;
            }
            case 7 -> {
                scroll.stop();
                return;
            }
            default -> {
                return;
            }
        }
        target.events().onPointerEvent(
                new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y - target.decorationHeight(), 0, 0,
                        button, grab.buttons(), keyboard.modifiers(), System.nanoTime()));
        if (op == 1 && hover == target) {
            scroll.reset();
            hover = null;
        }
    }

    /// Publishes a combined sample on frame boundaries or immediately on older seats.
    private void flushScroll() {
        @Nullable
        var event = scroll.finish(x, y - (hover == null ? 0 : hover.decorationHeight()), grab.buttons(),
                keyboard.modifiers());
        if (event != null && hover != null)
            hover.events().onPointerEvent(event);
    }

    /// Resolves keycodes with the compositor's keymap.
    private void keyboard(int op, MemorySegment a) {
        switch (op) {
            case 0 -> keyboard.keymap(number(a, 0), number(a, 1), number(a, 2));
            case 1 -> {
                focus = host.surfaces.get(object(a, 1).address());
                if (focus != null)
                    focus.events().onFocusChanged(true);
            }
            case 2 -> {
                keyboard.clearModifiers();
                if (focus != null && !focus.isClosed())
                    focus.events().onFocusChanged(false);
                focus = null;
            }
            case 3 -> {
                serial = number(a, 0);
                var event = keyboard.key(number(a, 2), number(a, 3) != 0);
                if (focus != null && !focus.isClosed())
                    focus.events().onKeyEvent(event);
            }
            case 4 -> keyboard.updateMask(number(a, 1), number(a, 2), number(a, 3), number(a, 4));
        }
    }

    /// Captures each contact until its up or cancellation.
    private void touch(int op, MemorySegment a) {
        if (op == 4) {
            var cancelled = Map.copyOf(contacts);
            contacts.clear();
            cancelled.forEach((id, c) -> contact(id, c, CANCEL));
        } else if (op <= 2) {
            int id = number(a, 3 - op);
            @Nullable
            var c = contacts.get(id);
            if (op == 0) {
                serial = number(a, 0);
                @Nullable
                var target = host.surfaces.get(object(a, 2).address());
                if (target == null)
                    return;
                c = new Contact(target, fixed(a, 4), fixed(a, 5));
            }
            if (c == null)
                return;
            if (op == 2)
                c = new Contact(c.surface(), fixed(a, 2), fixed(a, 3));
            if (op == 1)
                contacts.remove(id);
            else
                contacts.put(id, c);
            contact(id, c, op == 0 ? DOWN : op == 1 ? UP : MOVE);
        }
    }

    /// Delivers a touch sample.
    private void contact(int id, Contact c, HostPointerAction action) {
        if (!c.surface().isClosed())
            c.surface().events().onPointerEvent(new HostPointerEvent(id + 2,
                    HostPointerKind.TOUCH, action, c.x(), c.y() - c.surface().decorationHeight(), 0, 0, 1,
                    action == DOWN || action == MOVE ? 1 : 0,
                    keyboard.modifiers(), System.nanoTime()));
    }

    /// Releases the optional keymap.
    @Override
    public void close() {
        if (theme != null)
            theme.close();
        keyboard.close();
    }
}
