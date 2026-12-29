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

import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.xdg.internal.xcb.XCBAPI.*;

/// X drawable shared by top levels and override-redirect popups.
@SuppressWarnings("restricted")
@NotNullByDefault
abstract class XCBSurface extends XDGSurface {
    /// Display owning this drawable.
    final XCBHost host;

    /// Server connection.
    final XCBAPI api;

    /// Window resource ID.
    final int id;

    /// Drawing context.
    private final int gc;
    private final int depth;
    private @Nullable XCBSHM shm;

    /// Per-window drop transaction.
    final XCBXDND xdnd;
    final @Nullable XCBInputMethod ime;

    @Override
    public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == org.glavo.purefx.internal.glass.spi.ime.IMEInputCapability.class)
            return type.cast(ime);
        return super.queryCapability(type);
    }

    /// Mouse buttons currently held.
    private int buttons;

    void releaseButtons() {
        buttons = 0;
    }

    /// Logical input clipping reapplied after a resize.
    private @Nullable @Unmodifiable List<Rect> regions;

    XCBSurface(XCBHost host, Size size, boolean transparent) {
        super(host.loop, size, host.scale);
        this.host = host;
        api = host.api;
        boolean argb = transparent && host.supportsTransparentWindows();
        depth = argb ? 32 : u8(api.screen, 38);
        id = api.id();
        gc = api.id();
        shm = XCBSHM.open(api);
        var extent = metrics().physicalSize();
        try (var a = Arena.ofConfined()) {
            int events = 0x7f | 1 << 15 | 1 << 17 | 1 << 21 | 1 << 22;
            // A different depth from the root requires an explicit border pixel and colormap.
            int mask = (1 << 9) | (1 << 11); // override redirect and event mask
            if (argb)
                mask |= (1 << 3) | (1 << 13);
            var attributes = argb ? a.allocateFrom(JAVA_INT, 0, 1, events, host.argbColormap)
                    : a.allocateFrom(JAVA_INT, 1, events);
            api.request("create_window", depth, id, api.root, 0, 0, extent.width(), extent.height(), 0,
                    1, argb ? host.argbVisual : 0, mask, attributes);
            api.request("create_gc", gc, id, 0, MemorySegment.NULL);
        }
        xdnd = new XCBXDND(this);
        ime = host.session == null ? null : new XCBInputMethod(host.session, loop::post, rect -> {
            int origin = api.translate(id, api.root, 0, 0);
            return new Rect((origin >> 16) + rect.x() * host.scale, (short) origin + rect.y() * host.scale,
                    rect.width() * host.scale, rect.height() * host.scale);
        });
        host.windows.put(id, this);
    }

    /// Unsigned XID used by Vulkan WSI.
    @Override
    public long nativeHandle() {
        return Integer.toUnsignedLong(id);
    }

    /// Borrowed connection pointer.
    @Override
    public long nativeDisplayHandle() {
        return api.connection.address();
    }

    /// Native presentation family.
    @Override
    public NativeSurfaceKind nativeSurfaceKind() {
        return NativeSurfaceKind.XCB_WINDOW;
    }

    /// Packs damage into ZPixmap stripes bounded by the server's maximum request size.
    @Override
    protected long presentPixels(MemorySegment pixels, int width, int height, IntDamageRegion area) {
        if (area.isEmpty())
            return 0;
        if (depth != 24 && depth != 32)
            throw new UnsupportedOperationException("XCB needs a 32-bpp visual");
        if (shm != null) {
            try {
                if (shm.put(id, gc, pixels, width, height, depth, area))
                    return area.rects().stream()
                            .mapToLong(r -> 4L * r.width() * r.height()).sum();
            } catch (UnsupportedOperationException missingSymbol) {
                // Older clients may lack the checked request entry points.
            }
            shm.close();
            shm = null;
        }
        int max = Math.min(api.maxBytes, 1 << 20);
        for (var damage : area.rects())
            upload(pixels, width, damage, depth, max);
        api.request("flush");
        return 0;
    }

    /// Uploads a single rectangle within the server's maximum request length.
    private void upload(MemorySegment pixels, int width, IntRect damage, int depth, int max) {
        try (var a = Arena.ofConfined()) {
            boolean direct = pixels.isNative() && damage.width() == width && 4L * width <= max;
            var scratch = direct ? MemorySegment.NULL
                    : a.allocate(Math.min(max, 4L * damage.width() * damage.height()), 4);
            for (int x = damage.x(); x < damage.right();) {
                int w = Math.min(damage.right() - x, max / 4);
                int stride = w * 4;
                for (int y = damage.y(); y < damage.bottom();) {
                    int rows = Math.min(damage.bottom() - y, max / stride);
                    if (!direct) {
                        for (int i = 0; i < rows; i++) {
                            MemorySegment.copy(pixels, ((long) (y + i) * width + x) * 4,
                                    scratch, (long) i * stride, stride);
                        }
                    }
                    var bytes = direct ? pixels.asSlice((long) y * stride, (long) rows * stride) : scratch;
                    api.request("put_image", 2, id, gc, w, rows, x, y, 0, depth, rows * stride, bytes);
                    y += rows;
                }
                x += w;
            }
        }
    }

    /// Selects a display-cached cursor.
    @Override
    protected void cursorChanged(CursorShape shape) {
        try (var a = Arena.ofConfined()) {
            api.request("change_window_attributes", id, 1 << 14, a.allocateFrom(JAVA_INT, host.cursor(shape)));
        }
    }

    /// Disables WM decorations for merged titlebars.
    @Override
    protected void decorationChanged(TitlebarMode mode) {
        api.words(id, "_MOTIF_WM_HINTS", api.atom("_MOTIF_WM_HINTS"), 2, 0, mode == TitlebarMode.MERGED ? 0 : 1, 0, 0);
    }

    /// Requests the above-normal EWMH layer.
    @Override
    protected void stackingChanged(boolean top) {
        api.message(api.root, id, "_NET_WM_STATE", top ? 1 : 0, api.atom("_NET_WM_STATE_ABOVE"), 0, 1);
    }

    /// SHAPE Rectangles request sent through libxcb without an extension library.
    @Override
    protected void inputChanged(@Nullable @Unmodifiable List<Rect> rectangles) {
        regions = rectangles;
        var ext = api.x.p("xcb_get_extension_data", api.connection, api.shape);
        if (ext.equals(MemorySegment.NULL) || u8(ext.reinterpret(32), 8) == 0)
            return;
        var size = metrics().logicalSize();
        var bounds = new Rect(0, 0, size.width(), size.height());
        var list = rectangles == null ? List.of(bounds) : rectangles;
        try (var a = Arena.ofConfined()) {
            var bytes = a.allocate(16L + 8L * list.size(), 4);
            bytes.set(JAVA_BYTE, 5, (byte) 2);
            bytes.set(JAVA_INT, 8, id);
            long offset = 16;
            for (var item : list) {
                var r = bounds.intersect(item);
                int x = Math.round(r.x() * host.scale), y = Math.round(r.y() * host.scale);
                bytes.set(JAVA_SHORT, offset, (short) x);
                bytes.set(JAVA_SHORT, offset + 2, (short) y);
                bytes.set(JAVA_SHORT, offset + 4, (short) (Math.round(r.maxX() * host.scale) - x));
                bytes.set(JAVA_SHORT, offset + 6, (short) (Math.round(r.maxY() * host.scale) - y));
                offset += 8;
            }
            var request = a.allocate(24, 8);
            request.set(JAVA_LONG, 0, 1);
            request.set(ADDRESS, 8, api.shape);
            request.set(JAVA_BYTE, 16, (byte) 1);
            request.set(JAVA_BYTE, 17, (byte) 1);
            // XCB reserves the preceding two iovecs for request headers.
            var iov = a.allocate(48, 8).asSlice(32);
            iov.set(ADDRESS, 0, bytes);
            iov.set(JAVA_LONG, 8, bytes.byteSize());
            api.request("send_request", 0, iov, request);
        }
    }

    /// Handles geometry, mapping, pointer, focus and protocol events.
    void event(int type, MemorySegment e) {
        switch (type) {
            case 4, 5, 6, 7, 8 -> pointer(type, e);
            case 9, 10 -> events().onFocusChanged(type == 9);
            case 12 -> {
                if (u16(e, 16) == 0)
                    repaint();
            }
            case 18 -> visible(false);
            case 19, 21 -> { // MapNotify, ReparentNotify
                if (type == 19)
                    visible(true);
                // The WM may have moved the frame without resizing the client.
                if (this instanceof XCBWindowSurface)
                    events().onMoved();
            }
            case 22 -> {
                // Earlier ConfigureNotify events can arrive after a newer client resize.
                var size = new Size(u16(e, 20) / host.scale, u16(e, 22) / host.scale);
                if (!metrics().logicalSize().equals(size)) {
                    var reply = api.reply("get_geometry", api.request("get_geometry", id));
                    try {
                        size = new Size(u16(reply, 16) / host.scale, u16(reply, 18) / host.scale);
                    } finally {
                        api.free(reply);
                    }
                }
                events().onMoved();
                if (!metrics().logicalSize().equals(size)) {
                    updateMetrics(size, host.scale);
                    if (regions != null)
                        inputChanged(regions);
                }
            }
            case 28 -> {
                if (e.get(JAVA_INT, 8) == api.atom("_NET_WM_STATE")) {
                    var states = java.nio.ByteBuffer.wrap(api.property(id, api.atom("_NET_WM_STATE"), 4, false))
                            .order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
                    boolean hidden = false, horizontal = false, vertical = false;
                    while (states.hasRemaining()) {
                        int atom = states.get();
                        hidden |= atom == api.atom("_NET_WM_STATE_HIDDEN");
                        horizontal |= atom == api.atom("_NET_WM_STATE_MAXIMIZED_HORZ");
                        vertical |= atom == api.atom("_NET_WM_STATE_MAXIMIZED_VERT");
                    }
                    events().onWindowStateChanged(hidden, horizontal && vertical);
                }
            }
            case 33 -> {
                int atom = e.get(JAVA_INT, 8);
                if (atom == api.atom("WM_PROTOCOLS") && e.get(JAVA_INT, 12) == api.atom("WM_DELETE_WINDOW")) {
                    events().onCloseRequested();
                } else
                    xdnd.message(atom, e);
            }
            default -> {
                /* Unselected events. */ }
        }
    }

    /// Converts physical X input to logical PureFX pointer events.
    private void pointer(int type, MemorySegment e) {
        float x = e.get(JAVA_SHORT, 24) / host.scale, y = e.get(JAVA_SHORT, 26) / host.scale;
        int detail = u8(e, 1);
        boolean scroll = type <= 5 && detail >= 4 && detail <= 7;
        if (scroll && type == 5)
            return;
        int button = type <= 5 && !scroll ? XDGKeymap.x11Button(detail) : 0;
        if (type == 4 && button == 1 && titlebarMode() == TitlebarMode.MERGED) {
            switch (hit(x, y)) {
                case CLIENT -> {
                }
                case DRAG_AREA -> {
                    api.request("ungrab_pointer", 0);
                    api.message(api.root, id, "_NET_WM_MOVERESIZE", e.get(JAVA_SHORT, 20), e.get(JAVA_SHORT, 22), 8, 1,
                            1);
                    return;
                }
                case MINIMIZE_BUTTON -> {
                    api.message(api.root, id, "WM_CHANGE_STATE", 3);
                    return;
                }
                case MAXIMIZE_BUTTON -> {
                    api.message(api.root, id, "_NET_WM_STATE", 2, api.atom("_NET_WM_STATE_MAXIMIZED_VERT"),
                            api.atom("_NET_WM_STATE_MAXIMIZED_HORZ"), 1);
                    return;
                }
                case CLOSE_BUTTON -> {
                    events().onCloseRequested();
                    return;
                }
            }
        }
        if (type == 4)
            buttons |= button;
        if (type == 5)
            buttons &= ~button;
        var action = switch (type) {
            case 4 -> scroll ? HostPointerAction.SCROLL : HostPointerAction.DOWN;
            case 5 -> HostPointerAction.UP;
            case 7 -> HostPointerAction.ENTER;
            case 8 -> HostPointerAction.LEAVE;
            default -> HostPointerAction.MOVE;
        };
        float delta = scroll ? (detail % 2 == 0 ? -48f : 48f) : 0;
        events().onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, action, x, y,
                detail >= 6 ? delta : 0, detail < 6 ? delta : 0, button, buttons,
                XDGKeymap.modifiers(u16(e, 28)), System.nanoTime(),
                scroll ? HostScrollSource.WHEEL : HostScrollSource.UNKNOWN, HostScrollPhase.NONE, false, false));
    }

    @Override
    protected void trim() {
        if (shm != null)
            shm.close();
    }

    /// Releases the drawable after the application has retired the swapchain.
    @Override
    protected void destroy() {
        trim();
        host.windows.remove(id);
        if (ime != null)
            ime.close();
        api.request("free_gc", gc);
        api.request("destroy_window", id);
        api.request("flush");
    }
}
