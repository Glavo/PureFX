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

import org.glavo.purefx.internal.glass.xdg.internal.XDGURIList;
import org.glavo.purefx.internal.glass.xdg.internal.XDGDropFormats;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/// XDND v5 target supporting URI lists and UTF-8 plain text.
@NotNullByDefault
final class XCBXDND {
    /// Target client window.
    private final XCBSurface surface;

    /// Native channel.
    private final XCBAPI api;

    /// Negotiated atoms.
    private final int uri, text, copy, property;

    /// Current source window, format and accepted action.
    private int source, format, action;
    private DataTransfer preview = DataTransfer.empty();
    private boolean entered;
    private int modifiers;

    /// Last logical position.
    private float x, y;

    /// Advertises the highest supported protocol version.
    XCBXDND(XCBSurface surface) {
        this.surface = surface;
        api = surface.api;
        uri = api.atom(DataTransfer.TEXT_URI_LIST);
        text = api.atom(DataTransfer.TEXT_PLAIN);
        copy = api.atom("XdndActionCopy");
        property = api.atom("_PUREFX_DROP");
        api.words(surface.id, "XdndAware", 4, 5);
    }

    /// Sends drag transitions to the application.
    private int notify(DropAction phase, DataTransfer data) {
        var effect = surface.drop(new HostDropEvent(phase, x, y, data, modifiers));
        return switch (effect) {
            case COPY -> copy;
            case LINK -> api.atom("XdndActionLink");
            case MOVE -> api.atom("XdndActionMove");
            case NONE -> 0;
        };
    }

    /// Negotiates a type and converts root coordinates to local logical units.
    void message(int type, MemorySegment event) {
        int sender = event.get(JAVA_INT, 12);
        if (type == api.atom("XdndEnter")) {
            source = sender;
            format = action = 0;
            entered = false;
            boolean plain = false, uris = false;
            var types = (event.get(JAVA_INT, 16) & 1) != 0
                    ? MemorySegment.ofArray(api.property(source, api.atom("XdndTypeList"), 4, false))
                    : event.asSlice(20, 12);
            for (long at = 0; at + 4 <= types.byteSize(); at += 4) {
                int offered = types.get(JAVA_INT_UNALIGNED, at);
                if (offered == uri) {
                    format = offered;
                    uris = true;
                } else if (offered == text || offered == api.atom("UTF8_STRING")
                        || offered == api.atom("text/plain;charset=utf-8")) {
                    if (format == 0)
                        format = offered;
                    plain = true;
                }
            }
            preview = XDGDropFormats.preview(plain, uris);
        } else if (source != 0 && source == sender) {
            if (type == api.atom("XdndPosition")) {
                int root = event.get(JAVA_INT, 20);
                int local = api.translate(api.root, surface.id, root >> 16, (short) root);
                x = (local >> 16) / surface.metrics().scaleFactor();
                y = (short) local / surface.metrics().scaleFactor();
                modifiers = event.get(JAVA_INT, 28) == api.atom("XdndActionMove") ? 1 : 0;
                if (!entered) {
                    entered = true;
                    notify(DropAction.ENTER, preview);
                }
                action = format == 0 ? 0 : notify(DropAction.OVER, preview);
                api.message(source, source, "XdndStatus", surface.id, action == 0 ? 2 : 3, 0, 0, action);
            } else if (type == api.atom("XdndLeave")) {
                source = 0;
                if (entered)
                    notify(DropAction.LEAVE, DataTransfer.empty());
            } else if (type == api.atom("XdndDrop")) {
                if (action == 0)
                    finish(0);
                else
                    api.request("convert_selection", surface.id, api.atom("XdndSelection"), format,
                            property, event.get(JAVA_INT, 20));
            }
        }
    }

    /// Completes the drop after a successful asynchronous conversion.
    void finish(int prop) {
        if (source == 0)
            return;
        int result = 0;
        try {
            if (prop != property || format == 0) {
                if (entered)
                    notify(DropAction.LEAVE, DataTransfer.empty());
                return;
            }
            byte[] bytes = api.property(surface.id, prop, format, true);
            if (bytes.length == 0) {
                if (entered)
                    notify(DropAction.LEAVE, DataTransfer.empty());
                return;
            }
            String content = new String(bytes, UTF_8);
            var data = format == uri ? DataTransfer.builder().putBytes(DataTransfer.TEXT_URI_LIST, bytes)
                    .putText(String.join("\n", XDGURIList.parse(content).stream().map(Object::toString).toList()))
                    .build()
                    : DataTransfer.ofText(content);
            result = notify(DropAction.DROP, data);
        } finally {
            api.message(source, source, "XdndFinished", surface.id, result == 0 ? 0 : 1, result);
            source = 0;
        }
    }
}
