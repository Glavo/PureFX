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

import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.host.DisplayInfo;
import org.glavo.purefx.internal.glass.xdg.internal.XDGCall;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Uses RandR 1.5 logical monitors, falling back to X screen geometry on older servers.
@SuppressWarnings("restricted")
final class XCBRandR {
    private final XCBAPI api;
    private final XDGCall library;
    private final int firstEvent;

    private XCBRandR(XCBAPI api, XDGCall library, int firstEvent) {
        this.api = api;
        this.library = library;
        this.firstEvent = firstEvent;
    }

    static XCBRandR open(XCBAPI api) {
        try {
            var lib = XDGCall.loadAny(api.arena, List.of("libxcb-randr.so.0", "libxcb-randr.so"), Map.of(
                    "xcb_randr_select_input", "ipis", "xcb_randr_get_monitors", "ipib",
                    "xcb_randr_get_monitors_reply", "ppip"));
            var key = lib.find("xcb_randr_id");
            if (key == null || lib.find("xcb_randr_get_monitors") == null)
                return null;
            var ext = api.x.p("xcb_get_extension_data", api.connection, key);
            if (ext.equals(NULL) || XCBAPI.u8(ext.reinterpret(32), 8) == 0)
                return null;
            lib.i("xcb_randr_select_input", api.connection, api.root, 7);
            return new XCBRandR(api, lib, XCBAPI.u8(ext.reinterpret(32), 10));
        } catch (IllegalArgumentException | LinkageError | UnsupportedOperationException unavailable) {
            return null;
        }
    }

    boolean handles(int type) {
        return type == firstEvent || type == firstEvent + 1;
    }

    List<DisplayInfo> outputs(float scale) {
        int cookie = library.i("xcb_randr_get_monitors", api.connection, api.root, 1);
        var reply = library.p("xcb_randr_get_monitors_reply", api.connection, cookie, NULL);
        if (reply.equals(NULL))
            return List.of();
        try {
            var header = reply.reinterpret(32);
            long bytes = 4L * Integer.toUnsignedLong(header.get(JAVA_INT, 4));
            if (bytes > 1 << 20)
                return List.of();
            return parse(reply.reinterpret(32 + bytes), scale);
        } finally {
            api.free(reply);
        }
    }

    static List<DisplayInfo> parse(MemorySegment reply, float scale) {
        var result = new ArrayList<DisplayInfo>();
        int count = reply.get(JAVA_INT, 12);
        for (int i = 0, at = 32; i < count; i++) {
            if (at + 24 > reply.byteSize())
                return List.of();
            long name = Integer.toUnsignedLong(reply.get(JAVA_INT, at));
            boolean primary = XCBAPI.u8(reply, at + 4) != 0;
            int x = reply.get(JAVA_SHORT, at + 8), y = reply.get(JAVA_SHORT, at + 10);
            int w = XCBAPI.u16(reply, at + 12), h = XCBAPI.u16(reply, at + 14);
            at += 24 + 4 * XCBAPI.u16(reply, at + 6);
            if (at > reply.byteSize())
                return List.of();
            if (w == 0 || h == 0)
                continue;
            var bounds = new Rect(x / scale, y / scale, w / scale, h / scale);
            result.add(new DisplayInfo(name, "X11-" + name, primary, bounds, bounds, new IntRect(x, y, w, h), scale));
        }
        return result;
    }
}
