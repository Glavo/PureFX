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

import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.xdg.internal.XDGDropFormats;
import org.glavo.purefx.internal.glass.xdg.internal.XDGKeymap;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.stream.IntStream;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/// XDND source backed by the implicit pointer grab established by ButtonPress.
final class XCBDrag {
    final XCBSurface source;
    final DataTransfer data;
    private final XCBHost host;
    private final XCBAPI api;
    private final int actions;
    private final int[] types;
    private final int selection;
    private Runnable cancelDropTimeout = () -> {
    };
    private int target, version, accepted, result;
    private int position, timestamp, proposed;
    private boolean waiting, pending, released, dropped, done, lostOwnership;

    XCBDrag(XCBSurface source, DataTransfer data, int actions) {
        this.source = source;
        this.host = source.host;
        this.api = source.api;
        this.data = data;
        this.actions = actions & 7;
        this.types = host.selection.targets(data);
        this.selection = api.atom("XdndSelection");
    }

    private int atom(int effect) {
        return switch (effect) {
            case 1 -> api.atom("XdndActionCopy");
            case 2 -> api.atom("XdndActionMove");
            case 4 -> api.atom("XdndActionLink");
            default -> 0;
        };
    }

    private int action(int atom) {
        for (int bit = 1; bit <= 4; bit <<= 1) {
            if ((actions & bit) != 0 && atom(bit) == atom)
                return bit;
        }
        return 0;
    }

    int run(MemorySegment initial) {
        if (types.length == 0)
            return 0;
        int[] offers = IntStream.of(1, 2, 4).filter(bit -> (bit & actions) != 0).map(this::atom).toArray();
        api.words(source.id, "XdndActionList", 4, offers);
        if (types.length > 3)
            api.words(source.id, "XdndTypeList", 4, types);
        api.request("set_selection_owner", source.id, selection, 0);
        Runnable cancel = () -> {
        };
        try {
            position(initial);
            cancel = host.loop.scheduleAt(System.nanoTime() + 120_000_000_000L, () -> done = true);
            host.loop.runNestedLoop(() -> !done && !source.isClosed());
            return result;
        } finally {
            cancel.run();
            cancelDropTimeout.run();
            leave();
            if (!lostOwnership && !source.isClosed()) {
                var owner = api.reply("get_selection_owner", api.request("get_selection_owner", selection));
                try {
                    if (owner.get(JAVA_INT, 8) == source.id)
                        api.request("set_selection_owner", 0, selection, 0);
                } finally {
                    api.free(owner);
                }
            }
            api.request("flush");
        }
    }

    private int type(int index) {
        return index < types.length ? types[index] : 0;
    }

    private int findTarget() {
        int parent = api.root;
        for (int depth = 0; depth < 32; depth++) {
            var pointer = api.reply("query_pointer", api.request("query_pointer", parent));
            int child;
            try {
                child = pointer.get(JAVA_INT, 12);
            } finally {
                api.free(pointer);
            }
            if (child == 0)
                break;
            var aware = api.property(child, api.atom("XdndAware"), 4, false);
            if (aware.length >= 4) {
                version = Math.min(5, ByteBuffer.wrap(aware).order(ByteOrder.nativeOrder()).getInt());
                if (version >= 3)
                    return child;
            }
            parent = child;
        }
        return 0;
    }

    private void leave() {
        if (target != 0 && !dropped)
            api.message(target, target, "XdndLeave", source.id);
        target = accepted = 0;
        waiting = pending = false;
    }

    private void position(MemorySegment event) {
        int destination = findTarget();
        if (target != destination) {
            leave();
            target = destination;
            if (target != 0)
                api.message(target, target, "XdndEnter", source.id,
                        (version << 24) | (types.length > 3 ? 1 : 0), type(0), type(1), type(2));
        }
        if (target == 0)
            return;
        int state = XCBAPI.u16(event, 28);
        proposed = atom(XDGDropFormats.preferredAction(actions, XDGKeymap.modifiers(state)));
        position = (event.get(JAVA_SHORT, 20) << 16) | XCBAPI.u16(event, 22);
        timestamp = event.get(JAVA_INT, 4);
        if (waiting)
            pending = true;
        else
            sendPosition();
    }

    private void sendPosition() {
        pending = false;
        waiting = true;
        api.message(target, target, "XdndPosition", source.id, 0, position, timestamp, proposed);
    }

    private void drop() {
        if (waiting)
            return;
        if (target == 0 || accepted == 0)
            done = true;
        else {
            dropped = true;
            api.message(target, target, "XdndDrop", source.id, 0, timestamp);
        }
    }

    boolean event(int type, MemorySegment event) {
        if (done)
            return false;
        if (type == 29 && event.get(JAVA_INT, 12) == selection) {
            lostOwnership = done = true;
            return true;
        }
        if (!released && type == 2 && host.symbol(XCBAPI.u8(event, 1), 0) == 0xff1b) {
            done = true;
            return true;
        }
        if (!released && (type == 6 || type == 5)) {
            try {
                position(event);
                if (type == 5) {
                    released = true;
                    source.releaseButtons();
                    cancelDropTimeout = host.loop.scheduleAt(System.nanoTime() + 10_000_000_000L, () -> done = true);
                    drop();
                }
            } catch (IllegalStateException unavailable) {
                done = true;
            }
            return true;
        }
        if (type != 33 || target == 0 || event.get(JAVA_INT, 4) != source.id
                || event.get(JAVA_INT, 12) != target)
            return false;
        int name = event.get(JAVA_INT, 8);
        if (name == api.atom("XdndStatus") && waiting) {
            waiting = false;
            accepted = (event.get(JAVA_INT, 16) & 1) == 0 ? 0 : action(event.get(JAVA_INT, 28));
            if (pending)
                sendPosition();
            else if (released)
                drop();
            return true;
        }
        if (name == api.atom("XdndFinished") && dropped) {
            result = version < 5 ? accepted : (event.get(JAVA_INT, 16) & 1) == 0 ? 0 : action(event.get(JAVA_INT, 20));
            done = true;
            return true;
        }
        return false;
    }
}
