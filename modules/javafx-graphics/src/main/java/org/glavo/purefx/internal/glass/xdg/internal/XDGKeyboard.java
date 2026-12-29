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

package org.glavo.purefx.internal.glass.xdg.internal;

import com.sun.glass.events.KeyEvent;
import org.glavo.purefx.internal.glass.spi.surface.HostKeyAction;
import org.glavo.purefx.internal.glass.spi.surface.HostKeyEvent;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// XKB layouts supplied by the Wayland compositor or the X server.
@NotNullByDefault
public final class XDGKeyboard implements AutoCloseable {
    /// Keymap file operations.
    private static final @Unmodifiable Map<String, String> LIBC = Map.of("pread", "lipll", "close", "ii");

    /// Functions used for XKB text and modifier state.
    private static final @Unmodifiable Map<String, String> XKB = Map.ofEntries(
            Map.entry("xkb_context_new", "pi"), Map.entry("xkb_context_unref", "vp"),
            Map.entry("xkb_keymap_new_from_string", "pppii"), Map.entry("xkb_keymap_unref", "vp"),
            Map.entry("xkb_state_new", "pp"), Map.entry("xkb_state_unref", "vp"),
            Map.entry("xkb_state_get_keymap", "pp"), Map.entry("xkb_state_led_name_is_active", "ipp"),
            Map.entry("xkb_state_update_mask", "ipiiiiii"), Map.entry("xkb_state_mod_name_is_active", "ippi"),
            Map.entry("xkb_state_key_get_one_sym", "ipi"), Map.entry("xkb_state_key_get_utf8", "ipipl"));
    /// Lifetime of the library handles and reusable key text buffer.
    private final Arena arena = Arena.ofConfined();

    /// Owned keymap file descriptors must also be closed without XKB.
    private final XDGCall libc = XDGCall.libc(LIBC);

    /// Optional native keyboard operations.
    private final @Nullable XDGCall xkb;

    /// UTF-8 output including the terminator.
    private final MemorySegment buffer = arena.allocate(128);

    /// Modifier names in host mask order.
    private final MemorySegment @Unmodifiable [] names = {
        arena.allocateFrom("Shift"), arena.allocateFrom("Control"),
        arena.allocateFrom("Mod1"), arena.allocateFrom("Mod4") };
    private final MemorySegment capsLock = arena.allocateFrom("Caps Lock");
    private final MemorySegment numLock = arena.allocateFrom("Num Lock");
    private boolean modifiersKnown;
    private int device;

    /// Compiled state retains its keymap.
    private MemorySegment state = NULL;
    private @Nullable XDGCall x11;

    /// Last effective host modifiers.
    private int modifiers;

    /// Last compositor modifier bits for fallback text.
    private int rawMask;

    /// Missing xkbcommon selects the evdev fallback.
    public XDGKeyboard() {
        @Nullable
        XDGCall library;
        try {
            library = XDGCall.loadAny(arena, java.util.List.of("libxkbcommon.so.0", "libxkbcommon.so"), XKB);
        } catch (IllegalArgumentException | UnsatisfiedLinkError missing) {
            library = null;
        }
        xkb = library;
    }

    public boolean connectX11(MemorySegment connection) {
        if (xkb == null)
            return false;
        release();
        try {
            if (x11 == null) {
                XDGCall.loadAny(arena, java.util.List.of("libxcb-xkb.so.1", "libxcb-xkb.so"), Map.of());
                x11 = XDGCall.loadAny(arena, java.util.List.of("libxkbcommon-x11.so.0", "libxkbcommon-x11.so"),
                        Map.of("xkb_x11_setup_xkb_extension", "ipssipppp",
                                "xkb_x11_get_core_keyboard_device_id", "ip",
                                "xkb_x11_keymap_new_from_device", "pppii",
                                "xkb_x11_state_new_from_device", "pppi"));
            }
            if (x11.i("xkb_x11_setup_xkb_extension", connection, 1, 0, 0, NULL, NULL, NULL, NULL) == 0)
                return false;
            device = x11.i("xkb_x11_get_core_keyboard_device_id", connection);
            if (device < 0)
                return false;
            var context = xkb.p("xkb_context_new", 0);
            if (context.equals(NULL))
                return false;
            try {
                var map = x11.p("xkb_x11_keymap_new_from_device", context, connection, device, 0);
                if (map.equals(NULL))
                    return false;
                try {
                    state = x11.p("xkb_x11_state_new_from_device", map, connection, device);
                    return !state.equals(NULL);
                } finally {
                    xkb.v("xkb_keymap_unref", map);
                }
            } finally {
                xkb.v("xkb_context_unref", context);
            }
        } catch (IllegalArgumentException | LinkageError | UnsupportedOperationException missing) {
            return false;
        }
    }

    public int keysym(int code) {
        return xkb == null || state.equals(NULL) ? 0 : xkb.i("xkb_state_key_get_one_sym", state, code);
    }

    /// Consumes the keymap file descriptor even for unsupported formats.
    public void keymap(int format, int fd, int size) {
        try (var scratch = Arena.ofConfined()) {
            release();
            if (format != 1 || xkb == null || size < 1 || size > 16 * 1024 * 1024)
                return;
            var bytes = scratch.allocate(size);
            long at = 0;
            while (at < size) {
                long count = libc.l("pread", fd, bytes.asSlice(at), size - at, at);
                if (count <= 0)
                    return;
                at += count;
            }
            if (bytes.get(JAVA_BYTE, size - 1) != 0)
                return;
            var context = xkb.p("xkb_context_new", 0);
            if (context.equals(NULL))
                return;
            try {
                var map = xkb.p("xkb_keymap_new_from_string", context, bytes, 1, 0);
                if (map.equals(NULL))
                    return;
                try {
                    state = xkb.p("xkb_state_new", map);
                } finally {
                    xkb.v("xkb_keymap_unref", map);
                }
            } finally {
                xkb.v("xkb_context_unref", context);
            }
        } finally {
            libc.i("close", fd);
        }
    }

    /// Applies the compositor's authoritative modifier and layout masks.
    public void updateMask(int depressed, int latched, int locked, int group) {
        modifiersKnown = true;
        rawMask = depressed | latched | locked;
        if (xkb == null || state.equals(NULL)) {
            modifiers = XDGKeymap.modifiers(rawMask);
            return;
        }
        xkb.i("xkb_state_update_mask", state, depressed, latched, locked, 0, 0, group);
        modifiers = 0;
        for (int i = 0; i < names.length; i++) {
            if (xkb.i("xkb_state_mod_name_is_active", state, names[i], 8) > 0)
                modifiers |= 1 << i;
        }
    }

    public void clearModifiers() {
        rawMask = modifiers = 0;
        modifiersKnown = false;
    }

    public int keyLockState(int keyCode) {
        return modifiersKnown ? ledState(state, keyCode) : KeyEvent.KEY_LOCK_UNKNOWN;
    }

    /// X11 key events carry the mask from before the key transition.
    public int x11KeyLockState(MemorySegment connection, int keyCode) {
        if (xkb == null || x11 == null || state.equals(NULL))
            return KeyEvent.KEY_LOCK_UNKNOWN;
        var keymap = xkb.p("xkb_state_get_keymap", state);
        var snapshot = x11.p("xkb_x11_state_new_from_device", keymap, connection, device);
        if (snapshot.equals(NULL))
            return KeyEvent.KEY_LOCK_UNKNOWN;
        try {
            return ledState(snapshot, keyCode);
        } finally {
            xkb.v("xkb_state_unref", snapshot);
        }
    }

    private int ledState(MemorySegment snapshot, int keyCode) {
        if (xkb == null || snapshot.equals(NULL))
            return KeyEvent.KEY_LOCK_UNKNOWN;
        var led = switch (keyCode) {
            case KeyEvent.VK_CAPS_LOCK -> capsLock;
            case KeyEvent.VK_NUM_LOCK -> numLock;
            default -> NULL;
        };
        return led.equals(NULL) ? KeyEvent.KEY_LOCK_UNKNOWN
                : xkb.i("xkb_state_led_name_is_active", snapshot, led);
    }

    /// Current host modifiers for keyboard and pointer input.
    public int modifiers() {
        return modifiers;
    }

    /// Resolves printable UTF-8 text on key down only.
    public HostKeyEvent key(int evdev, boolean down) {
        int code = evdev + 8;
        if (xkb == null || state.equals(NULL))
            return XDGKeymap.x11Key(code, 0, rawMask, down);
        int vk = XDGKeymap.keyCode(keysym(code), evdev);
        @Nullable
        String text = null;
        if (down && (modifiers & 14) == 0) {
            int count = xkb.i("xkb_state_key_get_utf8", state, code, buffer, buffer.byteSize());
            if (count > 0 && count < buffer.byteSize()) {
                String value = buffer.getString(0);
                if (!Character.isISOControl(value.codePointAt(0)))
                    text = value;
            }
        }
        return new HostKeyEvent(down ? HostKeyAction.DOWN : HostKeyAction.UP,
                vk, evdev, text, modifiers, System.nanoTime());
    }

    /// Retires a previous layout before a replacement.
    private void release() {
        if (xkb != null && !state.equals(NULL))
            xkb.v("xkb_state_unref", state);
        state = NULL;
        clearModifiers();
    }

    /// Releases the layout and both library handles.
    @Override
    public void close() {
        if (!arena.scope().isAlive())
            return;
        release();
        arena.close();
    }
}
