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

import org.glavo.purefx.internal.ffi.UnixABI;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.spi.clipboard.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandHost.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Clipboard and drop offers share a bounded pipe reader outside the display thread.
@NotNullByDefault
final class WaylandDataDevice implements ClipboardCapability {
    /// Wayland text alias.
    private static final String UTF8 = "text/plain;charset=utf-8";

    /// Native display.
    private final WaylandHost host;

    /// Seat data device, if available.
    private final MemorySegment device;

    /// Offers advertised before selection or drag enter.
    private final Map<Long, Set<String>> offers = new HashMap<>();

    /// Current selection.
    private MemorySegment selection = NULL;

    /// Active drag.
    private MemorySegment drag = NULL;

    /// Destination under the drag.
    private @Nullable WaylandSurface target;

    /// Logical position.
    private float x, y;

    /// Drag serial.
    private int serial;

    /// Accepted MIME.
    private @Nullable String accepted;

    /// Negotiated Wayland drag-and-drop action bitmask from wl_data_offer.action.
    private int dndAction;
    private boolean dragging;
    private DataTransfer preview = DataTransfer.empty();

    /// Most recent publication before the compositor reports new ownership.
    private @Nullable DataTransfer local;

    /// Registers on the seat if data transfer is advertised.
    WaylandDataDevice(WaylandHost host) {
        this.host = host;
        var manager = host.global("wl_data_device_manager");
        var seat = host.global("wl_seat");
        device = manager.address() == 0 || seat.address() == 0 ? NULL
                : host.create(manager, 1, "wl_data_device", seat);
        if (device.address() != 0)
            host.listen(device, this::event);
    }

    void surfaceClosed(WaylandSurface surface) {
        if (target == surface) {
            target = null;
            accepted = null;
        }
    }

    /// Dispatches offers and tracks their distinct drag and selection lifetimes.
    private void event(int op, MemorySegment args) {
        switch (op) {
            case 0 -> {
                var offer = object(args, 0);
                var formats = new LinkedHashSet<String>();
                offers.put(offer.address(), formats);
                host.listen(offer, (event, data) -> {
                    if (event == 0)
                        formats.add(string(data, 0));
                    else if (event == 2 && offer.address() == drag.address())
                        dndAction = number(data, 0);
                });
            }
            case 1 -> {
                target = host.surfaces.get(object(args, 1).address());
                serial = number(args, 0);
                drag = object(args, 4);
                dndAction = 0;
                accepted = null;
                preview = XDGDropFormats.preview(mime(drag, DataTransfer.TEXT_PLAIN) != null,
                        mime(drag, DataTransfer.TEXT_URI_LIST) != null);
                move(args, DropAction.ENTER);
            }
            case 2 -> {
                if (target != null)
                    deliver(target, DropAction.LEAVE, x, y, DataTransfer.empty());
                release(drag);
                drag = NULL;
                target = null;
                dndAction = 0;
            }
            case 3 -> move(args, DropAction.OVER);
            case 4 -> drop();
            case 5 -> {
                release(selection);
                selection = object(args, 0);
                local = null;
                if (change != null)
                    change.run();
            }
        }
    }

    /// Invokes a live target on the platform thread.
    private DropEffect deliver(WaylandSurface window, DropAction action, float px, float py, DataTransfer data) {
        if (window.isClosed())
            return DropEffect.NONE;
        return window.drop(
                new HostDropEvent(action, px, py - window.decorationHeight(), data, host.seat.keyboard.modifiers()));
    }

    /// Offers copy semantics for files and text.
    private void move(MemorySegment args, DropAction action) {
        int index = action == DropAction.ENTER ? 2 : 1;
        x = number(args, index) / 256f;
        y = number(args, index + 1) / 256f;
        if (drag.address() == 0 || target == null)
            return;
        accepted = mime(drag, DataTransfer.TEXT_URI_LIST);
        if (accepted == null)
            accepted = mime(drag, DataTransfer.TEXT_PLAIN);
        DropEffect effect = deliver(target, action, x, y, preview);
        if (action == DropAction.ENTER && target != null)
            effect = deliver(target, DropAction.OVER, x, y, preview);
        if (target == null || effect == DropEffect.NONE || effect == DropEffect.LINK)
            accepted = null;
        if (host.version(device) >= 3) {
            if (accepted == null)
                host.request(drag, 4, 0, 0);
            else {
                int mask = effect == DropEffect.MOVE ? 2 : 1;
                host.request(drag, 4, mask, mask);
            }
        }
        host.request(drag, 0, serial, accepted == null ? NULL : accepted);
    }

    /// Retains the proxy until all dropped bytes have arrived.
    private void drop() {
        if (target == null || accepted == null || drag.address() == 0) {
            release(drag);
            drag = NULL;
            target = null;
            return;
        }
        var dest = target;
        var offer = drag;
        int negotiated = dndAction;
        float px = x, py = y;
        target = null;
        drag = NULL;
        dndAction = 0;
        read(offer, accepted).whenComplete((value, failure) -> host.loop.post(() -> {
            try {
                if (failure == null && !host.closing) {
                    var result = deliver(dest, DropAction.DROP, px, py, value);
                    if (host.version(device) >= 3 && negotiated != 0 && result != DropEffect.NONE)
                        host.request(offer, 3);
                }
            } finally {
                if (!host.closing)
                    release(offer);
            }
        }));
    }

    /// Retires an offer.
    private void release(MemorySegment offer) {
        if (offers.remove(offer.address()) != null)
            host.destroy(offer, 2);
    }

    /// Chooses a standard MIME alias.
    private @Nullable String mime(MemorySegment offer, String mime) {
        var formats = offers.getOrDefault(offer.address(), Set.of());
        if (mime.equals(DataTransfer.TEXT_PLAIN) && formats.contains(UTF8))
            return UTF8;
        return formats.contains(mime) ? mime : null;
    }

    /// Exposes the most recent local selection or offered MIME types.
    @Override
    public boolean hasFormat(String mime) {
        return local != null ? local.hasMIME(mime) : mime(selection, mime) != null;
    }

    /// Reads each supported representation, falling back to the first offered type.
    @Override
    public CompletableFuture<DataTransfer> readAsync() {
        if (local != null)
            return CompletableFuture.completedFuture(local);
        var combined = CompletableFuture.completedFuture(DataTransfer.builder());
        boolean requested = false;
        for (String key : java.util.List.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML,
                DataTransfer.TEXT_URI_LIST, DataTransfer.IMAGE_PNG)) {
            @Nullable
            String offered = mime(selection, key);
            if (offered == null)
                continue;
            requested = true;
            combined = combined.thenCombine(read(selection, offered), (builder, part) -> {
                byte @Nullable [] bytes = part.getBytes(key);
                return bytes == null ? builder : builder.putBytes(key, bytes);
            });
        }
        if (requested)
            return combined.thenApply(DataTransfer.Builder::build);
        @Nullable
        String type = offers.getOrDefault(selection.address(), Set.of()).stream().findFirst().orElse(null);
        if (type == null)
            return CompletableFuture.completedFuture(DataTransfer.empty());
        return read(selection, type);
    }

    /// Sends one pipe end to the source and reads on a worker.
    private CompletableFuture<DataTransfer> read(MemorySegment offer, String type) {
        try (var scratch = Arena.ofConfined()) {
            var pipe = scratch.allocate(8, 4);
            if (!host.libc.pipe(pipe))
                return CompletableFuture.completedFuture(DataTransfer.empty());
            int reader = pipe.get(JAVA_INT, 0), writer = pipe.get(JAVA_INT, 4);
            try {
                host.request(offer, 1, type, writer);
                return CompletableFuture.supplyAsync(() -> receive(reader, type), host.transfers);
            } catch (Throwable failure) {
                host.libc.i("close", reader);
                throw failure;
            } finally {
                host.libc.i("close", writer);
            }
        }
    }

    /// Receives a bounded snapshot with a deadline on stalled transfers.
    private DataTransfer receive(int fd, String type) {
        try (var scratch = Arena.ofConfined()) {
            var data = new ByteArrayOutputStream();
            var block = scratch.allocate(8192);
            var abi = UnixABI.current();
            var poll = new PollFDs(scratch, abi.poll().layout(), 1);
            poll.set(0, fd, abi.poll().input());
            long deadline = System.nanoTime() + 10_000_000_000L;
            while (!host.closing && System.nanoTime() < deadline && data.size() <= (32 << 20)) {
                int ready = host.libc.poll(poll, 200);
                if (ready == 0)
                    continue;
                if (ready < 0) {
                    if (XDGCall.errno() == abi.eintr())
                        continue;
                    break;
                }
                int n = (int) host.libc.l("read", fd, block, block.byteSize());
                if (n < 0) {
                    if (XDGCall.errno() == abi.eintr())
                        continue;
                    break;
                }
                if (n == 0)
                    return DataTransfer.builder().putBytes(type.equals(UTF8) ? DataTransfer.TEXT_PLAIN : type,
                            data.toByteArray()).build();
                data.writeBytes(block.asSlice(0, n).toArray(JAVA_BYTE));
            }
            return DataTransfer.empty();
        } finally {
            host.libc.i("close", fd);
        }
    }

    int startDrag(DataTransfer value, int actions) {
        var origin = host.seat.grab.origin();
        // Version 3 adds completion notifications.
        int allowed = XDGDropFormats.waylandActions(actions);
        if (dragging || origin == null || origin.isClosed() || device.address() == 0
                || host.version(device) < 3 || allowed == 0)
            return 0;
        var source = host.create(host.global("wl_data_device_manager"), 0, "wl_data_source");
        var result = new CompletableFuture<Integer>();
        dragging = true;
        Runnable cancel = host.loop.scheduleAt(System.nanoTime() + 120_000_000_000L, () -> result.complete(0));
        try {
            int[] action = { 0 };
            host.listen(source, (op, args) -> {
                switch (op) {
                    case 1 -> writeOffer(value, args);
                    case 2 -> result.complete(0);
                    case 4 -> result.complete(action[0] & allowed);
                    case 5 -> action[0] = number(args, 0);
                }
            });
            advertise(source, value);
            host.request(source, 2, allowed);
            host.request(device, 0, source, origin.surface, NULL, host.seat.grab.serial());
            host.loop.runNestedLoop(() -> !result.isDone() && !origin.isClosed());
            return result.getNow(0);
        } finally {
            cancel.run();
            dragging = false;
            host.seat.grab.reset();
            host.destroy(source, 1);
        }
    }

    private void advertise(MemorySegment source, DataTransfer value) {
        for (String type : value.mimeTypes())
            host.request(source, 0, type);
        if (value.hasMIME(DataTransfer.TEXT_PLAIN) && !value.hasMIME(UTF8))
            host.request(source, 0, UTF8);
    }

    private void writeOffer(DataTransfer value, MemorySegment args) {
        String type = string(args, 0);
        int fd = number(args, 1);
        try {
            host.transfers.execute(() -> send(value, type, fd));
        } catch (RuntimeException failure) {
            host.libc.i("close", fd);
            throw failure;
        }
    }

    @Override
    public void write(DataTransfer value) {
        local = value;
        if (device.address() == 0 || host.seat.serial == 0) {
            if (change != null)
                change.run();
            return;
        }
        var source = host.create(host.global("wl_data_device_manager"), 0, "wl_data_source");
        host.listen(source, (op, a) -> {
            if (op == 2)
                host.destroy(source, 1);
            if (op == 1)
                writeOffer(value, a);
        });
        advertise(source, value);
        host.request(device, 1, source, host.seat.serial);
        if (change != null)
            change.run();
    }

    /// Writes at most PIPE_BUF bytes per readiness check.
    private void send(DataTransfer value, String type, int fd) {
        try (var scratch = Arena.ofConfined()) {
            byte @Nullable [] bytes = value.getBytes(type.equals(UTF8) ? DataTransfer.TEXT_PLAIN : type);
            if (bytes == null || bytes.length == 0)
                return;
            var data = scratch.allocateFrom(JAVA_BYTE, bytes);
            var abi = UnixABI.current();
            var poll = new PollFDs(scratch, abi.poll().layout(), 1);
            poll.set(0, fd, abi.poll().output());
            long deadline = System.nanoTime() + 10_000_000_000L;
            for (long at = 0; !host.closing && at < bytes.length && System.nanoTime() < deadline;) {
                int ready = host.libc.poll(poll, 200);
                if (ready == 0)
                    continue;
                if (ready < 0) {
                    if (XDGCall.errno() == abi.eintr())
                        continue;
                    break;
                }
                long n = host.libc.l("write", fd, data.asSlice(at), Math.min(abi.descriptors().pipeBuf(), bytes.length - at));
                if (n < 0 && XDGCall.errno() == abi.eintr())
                    continue;
                if (n <= 0)
                    break;
                at += n;
            }
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Existing selection callbacks require no additional protocol requests.
    private @Nullable Runnable change;

    /// Replaces the optional observer.
    @Override
    public void setChangeListener(@Nullable Runnable listener) {
        change = listener;
    }
}
