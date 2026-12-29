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

import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusConnection;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.xdg.internal.xcb.XCBAPI.*;

/// One XCB display and its platform-thread event stream.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class XCBHost implements XDGDisplay {
    /// Published desktop geometry.
    private final org.glavo.purefx.internal.glass.xdg.internal.XDGDisplays topology = new org.glavo.purefx.internal.glass.xdg.internal.XDGDisplays();

    @Override
    public int keyLockState(int keyCode) {
        return keyboard.x11KeyLockState(api.connection, keyCode);
    }

    /// Current output snapshot.
    @Override
    public org.glavo.purefx.internal.glass.xdg.internal.XDGDisplays topology() {
        return topology;
    }

    /// SPI scheduling owner.
    final XDGEventLoop loop;
    @Nullable
    DBusConnection session;

    public void attachSession(@Nullable DBusConnection session) {
        this.session = session;
    }

    /// Native connection.
    final XCBAPI api = new XCBAPI();

    /// Physical pixels per logical unit.
    final float scale;
    private final @Nullable XCBRandR randr;
    private final XDGKeyboard keyboard = new XDGKeyboard();
    private boolean useXKB;
    private int rootWidth, rootHeight;

    /// Live windows and popups.
    final Map<Integer, XCBSurface> windows = new HashMap<>();

    /// Selection owner independent of visible windows.
    final XCBSelection selection;
    @Nullable
    XCBDrag drag;
    private @Nullable XCBSurface pointerSource;
    private @Nullable MemorySegment pointerEvent;

    @Override
    public int startDrag(DataTransfer data, int actions) {
        loop.check();
        if (drag != null || pointerSource == null || pointerEvent == null || pointerSource.isClosed())
            return 0;
        drag = new XCBDrag(pointerSource, data, actions);
        try {
            return drag.run(pointerEvent);
        } finally {
            drag = null;
        }
    }

    final int argbVisual;
    final int argbColormap;
    private final boolean shaped;

    public boolean usesWindowShape() {
        return shaped;
    }

    public boolean supportsTransparentWindows() {
        return argbColormap != 0;
    }

    /// Cursor font shared across windows.
    private final int font;

    /// Allocated cursor handles.
    private final Map<CursorShape, Integer> cursors = new EnumMap<>(CursorShape.class);

    /// Keyboard mapping cache, invalidated by MappingNotify.
    private final Map<Integer, int[]> keymap = new HashMap<>();

    /// Connects and acquires display-local resources.
    public XCBHost(XDGEventLoop loop) {
        this.loop = loop;
        try {
            useXKB = keyboard.connectX11(api.connection);
            scale = scaleFactor();
            randr = XCBRandR.open(api);
            resizeRoot(u16(api.screen, 20), u16(api.screen, 22));
            api.request("change_window_attributes", api.root, 1 << 11, api.arena.allocateFrom(JAVA_INT, 1 << 17));
            selection = new XCBSelection(this);
            argbVisual = api.findArgbVisual();
            shaped = argbVisual == 0 && api.format.supportsBitmap() && api.hasShape();
            argbColormap = argbVisual == 0 ? 0 : api.id();
            if (argbColormap != 0)
                api.request("create_colormap", 0, argbColormap, api.root, argbVisual);
            font = api.id();
            api.request("open_font", font, 6, api.arena.allocateFrom("cursor"));
        } catch (Throwable t) {
            keyboard.close();
            api.close();
            throw t;
        }
    }

    /// The X screen is one virtual drawable, including all connected heads.
    private void resizeRoot(int w, int h) {
        rootWidth = w;
        rootHeight = h;
        if (randr != null) {
            var displays = randr.outputs(scale);
            if (!displays.isEmpty()) {
                topology.update(displays);
                return;
            }
        }
        var bounds = new org.glavo.purefx.internal.glass.base.geometry.Rect(0, 0, w / scale, h / scale);
        topology.update(
                List.of(new org.glavo.purefx.internal.glass.spi.host.DisplayInfo(Integer.toUnsignedLong(api.root),
                        "X11", true, bounds, bounds,
                        new org.glavo.purefx.internal.glass.base.geometry.IntRect(0, 0, w, h), scale)));
    }

    /// Prefers configured font DPI over physical screen size.
    private float scaleFactor() {
        float override = org.glavo.purefx.internal.glass.DesktopScale.override("glass.gtk.uiScale");
        if (override > 0)
            return override;
        var resources = new String(api.property(api.root, 23, 31, false), StandardCharsets.ISO_8859_1);
        for (String line : resources.split("\n")) {
            if (!line.startsWith("Xft.dpi:"))
                continue;
            try {
                float dpi = Float.parseFloat(line.substring(8).trim());
                if (dpi >= 48 && dpi <= 768)
                    return dpi / 96;
            } catch (NumberFormatException ignored) {
                /* Use screen geometry. */ }
        }
        int mm = u16(api.screen, 24);
        if (mm <= 0)
            return 1f;
        float scale = u16(api.screen, 20) * 25.4f / mm / 96f;
        return Math.clamp(Math.round(scale * 4) / 4f, 1f, 4f);
    }

    /// Builds a glyph cursor or an invisible one with a zero mask.
    int cursor(CursorShape shape) {
        return cursors.computeIfAbsent(shape, key -> {
            int glyph = XDGCursorMapper.x11(key);
            int id = api.id();
            if (glyph >= 0) {
                api.request("create_glyph_cursor", id, font, font, glyph, glyph + 1, 0, 0, 0, 65535, 65535, 65535);
            } else {
                int pixmap = api.id(), gc = api.id();
                api.request("create_pixmap", 1, pixmap, api.root, 1, 1);
                api.request("create_gc", gc, pixmap, 0, MemorySegment.NULL);
                api.request("put_image", 2, pixmap, gc, 1, 1, 0, 0, 0, 1, 4, api.arena.allocate(4));
                api.request("create_cursor", id, pixmap, pixmap, 0, 0, 0, 0, 0, 0, 0, 0);
                api.request("free_gc", gc);
                api.request("free_pixmap", pixmap);
            }
            return id;
        });
    }

    private @Nullable XCBRobotInput input;

    public @Nullable org.glavo.purefx.internal.glass.DesktopRobotInput robotInput() {
        try {
            if (input == null)
                input = new XCBRobotInput(this);
            return input;
        } catch (IllegalArgumentException | UnsupportedOperationException | LinkageError missing) {
            return null;
        }
    }

    /// Reads the active keyboard group from the server keymap.
    int symbol(int code, int state) {
        int[] symbols = keymap.computeIfAbsent(code, k -> {
            var r = api.reply("get_keyboard_mapping", api.request("get_keyboard_mapping", k, 1));
            try {
                int count = Math.min(u8(r, 1), r.get(JAVA_INT, 4));
                return r.reinterpret(32 + 4L * count).asSlice(32).toArray(JAVA_INT);
            } finally {
                api.free(r);
            }
        });
        if (symbols.length == 0)
            return 0;
        int group = ((state >> 13) & 3) * 2;
        if (group >= symbols.length || symbols[group] == 0)
            group = 0;
        int first = symbols[group];
        boolean shift = (state & 1) != 0;
        boolean unicode = (first >>> 24) == 1;
        boolean latinOrUnicode = first > 0 && (first < 0x100 || unicode);
        int cp = unicode ? first & 0xffffff : first;
        if (latinOrUnicode && Character.isLetter(cp) && (state & 2) != 0)
            shift = !shift;
        if (!shift)
            return first;
        if (group + 1 < symbols.length && symbols[group + 1] != 0)
            return symbols[group + 1];
        if (!latinOrUnicode)
            return first;
        int upper = Character.toUpperCase(cp);
        return unicode ? 0x01000000 | upper : upper;
    }

    /// Creates an initially unmapped top-level window.
    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        return new XCBWindowSurface(this, descriptor);
    }

    /// Socket polled alongside the wake pipe.
    @Override
    public int fd() {
        return api.request("get_file_descriptor");
    }

    /// Delivers queued events and flushes outgoing requests before blocking.
    @Override
    public boolean prepare() {
        drain();
        api.request("flush");
        api.check();
        return false;
    }

    /// Dispatches newly readable packets.
    @Override
    public void dispatch(boolean readable, boolean writable) {
        if (readable)
            drain();
    }

    /// Owns each event until dispatch finishes.
    private void drain() {
        for (;;) {
            var event = api.x.p("xcb_poll_for_event", api.connection);
            if (event.equals(MemorySegment.NULL))
                break;
            try {
                route(event.reinterpret(32));
            } catch (Throwable t) {
                loop.report(t);
            } finally {
                api.free(event);
            }
        }
        api.check();
    }

    /// Routes by the event-specific destination field.
    private void route(MemorySegment event) {
        int type = u8(event, 0) & 127;
        if (type == 0) {
            loop.report(new IllegalStateException("X11 error " + u8(event, 1) + " for request " + u8(event, 10)));
            return;
        }
        if (randr != null && randr.handles(type)) {
            resizeRoot(rootWidth, rootHeight);
            return;
        }
        if (type == 22 && event.get(JAVA_INT, 8) == api.root) {
            resizeRoot(u16(event, 20), u16(event, 22));
            return;
        }
        if (drag != null && drag.event(type, event))
            return;
        if (selection.notification(type, event))
            return;
        if (type == 28)
            selection.propertyChanged(event);
        if (type == 34) {
            keymap.clear();
            if (useXKB)
                useXKB = keyboard.connectX11(api.connection);
            return;
        }
        if (type >= 29 && type <= 31) {
            selection.event(type, event);
            return;
        }
        int offset = type >= 2 && type <= 8 ? 12 : type == 18 || type == 19 || type == 21 || type == 22 ? 8 : 4;
        @Nullable
        var window = windows.get(event.get(JAVA_INT, offset));
        if (window == null)
            return;
        if (type == 2 || type == 3) {
            int code = u8(event, 1), state = u16(event, 28);
            if (useXKB)
                keyboard.updateMask(state & 0xff, 0, 0, state >>> 13);
            int symbol = useXKB ? keyboard.keysym(code) : symbol(code, state);
            var key = useXKB ? keyboard.key(code - 8, type == 2) : XDGKeymap.x11Key(code, symbol, state, type == 2);
            if (window.ime == null)
                window.events().onKeyEvent(key);
            else
                window.ime.filter(symbol, code, state, type == 3, event.get(JAVA_INT, 4),
                        () -> window.events().onKeyEvent(key));
        } else if (type == 6) {
            var previousSource = pointerSource;
            var previousEvent = pointerEvent;
            pointerSource = window;
            pointerEvent = event;
            try {
                window.event(type, event);
            } finally {
                pointerSource = previousSource;
                pointerEvent = previousEvent;
            }
        } else
            window.event(type, event);
    }

    /// Claims CLIPBOARD.
    @Override
    public void write(DataTransfer data) {
        selection.write(data);
    }

    /// Requests UTF-8 text asynchronously.
    @Override
    public CompletableFuture<DataTransfer> readAsync() {
        return selection.readAsync();
    }

    /// Checks for an X selection owner.
    @Override
    public boolean hasFormat(String mime) {
        return selection.hasFormat(mime);
    }

    /// Disconnecting releases all server-side resources for this client.
    @Override
    public void close() {
        @Nullable
        RuntimeException first = null;
        try {
            for (var window : List.copyOf(windows.values())) {
                try {
                    window.close();
                } catch (RuntimeException failure) {
                    if (first == null)
                        first = failure;
                    else
                        first.addSuppressed(failure);
                }
            }
            if (argbColormap != 0)
                api.request("free_colormap", argbColormap);
            selection.close();
        } finally {
            keyboard.close();
            api.close();
        }
        if (first != null)
            throw first;
    }

    /// Observes changes from the native selection owner.
    @Override
    public void setChangeListener(@Nullable Runnable listener) {
        selection.setChangeListener(listener);
    }
}
