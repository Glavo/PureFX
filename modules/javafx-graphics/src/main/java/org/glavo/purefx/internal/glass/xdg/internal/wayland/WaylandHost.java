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
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.lang.invoke.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// One Wayland display and its default event queue.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class WaylandHost implements XDGDisplay {
    /// Published desktop geometry.
    private final org.glavo.purefx.internal.glass.xdg.internal.XDGDisplays topology = new org.glavo.purefx.internal.glass.xdg.internal.XDGDisplays();

    @Override
    public int keyLockState(int keyCode) {
        return seat.keyboard.keyLockState(keyCode);
    }

    /// Current output snapshot.
    @Override
    public org.glavo.purefx.internal.glass.xdg.internal.XDGDisplays topology() {
        return topology;
    }

    /// Current blur capability advertised by the background effect manager.
    boolean blurAvailable;

    /// Event payload borrowed until the callback returns.
    @NotNullByDefault
    interface Listener {
        /// Delivers one message with native wl_argument slots.
        void event(int opcode, MemorySegment args);
    }

    /// Protocol entry points.
    private static final @Unmodifiable Map<String, String> CLIENT = Map.ofEntries(
            Map.entry("wl_display_get_fd", "ip"), Map.entry("wl_display_roundtrip", "ip"),
            Map.entry("wl_display_create_queue", "pp"), Map.entry("wl_event_queue_destroy", "vp"),
            Map.entry("wl_proxy_set_queue", "vpp"), Map.entry("wl_display_roundtrip_queue", "ipp"),
            Map.entry("wl_display_prepare_read", "ip"), Map.entry("wl_display_cancel_read", "vp"),
            Map.entry("wl_display_read_events", "ip"), Map.entry("wl_display_dispatch_pending", "ip"),
            Map.entry("wl_display_flush", "ip"), Map.entry("wl_proxy_marshal_array_flags", "ppipiip"),
            Map.entry("wl_proxy_destroy", "vp"), Map.entry("wl_proxy_add_dispatcher", "ipppp"));
    /// Memory and transfer functions.
    private static final @Unmodifiable Map<String, String> LIBC = Map.ofEntries(
            Map.entry("memfd_create", "ipi"), Map.entry("shm_open", "ipii"), Map.entry("shm_unlink", "ip"),
            Map.entry("ftruncate", "iil"), Map.entry("mmap", "ppliiil"), Map.entry("munmap", "ipl"),
            Map.entry("pipe", "ip"), Map.entry("close", "ii"), Map.entry("read", "lipl"),
            Map.entry("write", "lipl"), Map.entry("poll", "ipli"), Map.entry("fcntl", "iiii"));

    /// Shared lifetime for the callback and libraries.
    private final Arena arena = Arena.ofShared();

    /// Event writer.
    final XDGEventLoop loop;

    /// Client ABI.
    private final XDGCall client;

    /// File descriptor operations.
    final XDGCall libc;

    /// Transfer workers joined before unloading libc.
    final ExecutorService transfers = Executors.newVirtualThreadPerTaskExecutor();
    final ExecutorService presentations = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("PureFX Wayland presentation").factory());
    /// Object descriptors.
    private final WaylandProtocolDefs defs;

    /// Shared dispatcher stub.
    private final MemorySegment stub;
    private final XDGConnection lease;
    final MemorySegment display;

    /// Global objects.
    private final Map<String, MemorySegment> globals = new HashMap<>();

    /// Proxy addresses and negotiated versions.
    private final Map<Long, Integer> versions = new HashMap<>();

    /// Event routing.
    private final Map<Long, Listener> listeners = new HashMap<>();

    /// Window and popup identities.
    final Map<Long, WaylandSurface> surfaces = new LinkedHashMap<>();

    /// Live output proxies keyed by global name.
    private final Map<Integer, MemorySegment> monitors = new HashMap<>();

    /// Complete geometry through the last wl_output.done.
    private final Map<Integer, org.glavo.purefx.internal.glass.spi.host.DisplayInfo> descriptions = new LinkedHashMap<>();

    /// Integer output scales.
    final Map<Long, Integer> outputs = new HashMap<>();

    /// Input devices.
    final WaylandSeat seat;

    /// Clipboard and drag transfers.
    final WaylandDataDevice data;

    /// Shutdown signal for pipe readers.
    volatile boolean closing;

    /// Negotiates the shell before accepting any windows.
    public WaylandHost(XDGEventLoop loop) {
        this.loop = loop;
        MemorySegment connected = NULL;
        try {
            client = XDGCall.loadAny(arena, java.util.List.of("libwayland-client.so.0", "libwayland-client.so"),
                    CLIENT);
            libc = XDGCall.libc(LIBC);
            var abi = XDGCall.descriptor("ippipp");
            var target = MethodHandles.lookup().findVirtual(WaylandHost.class, "route", abi.toMethodType());
            stub = Linker.nativeLinker().upcallStub(target.bindTo(this), abi, arena);
            lease = XDGConnection.acquire(NativeSurfaceKind.WAYLAND_SURFACE, false);
            connected = lease.pointer();
            display = connected;
            defs = lease.waylandProtocol();
            versions.put(display.address(), 1);
            var registry = create(display, 1, "wl_registry");
            listen(registry, (op, args) -> {
                if (op == 0)
                    bind(registry, number(args, 0), string(args, 1), number(args, 2));
                else if (op == 1) {
                    int id = number(args, 0);
                    @Nullable
                    var output = monitors.remove(id);
                    if (output != null) {
                        outputs.remove(output.address());
                        if (version(output) >= 3)
                            destroy(output, 0);
                        descriptions.remove(id);
                        topology.update(descriptions.values());
                        for (var surface : List.copyOf(surfaces.values()))
                            surface.rescale();
                    }
                }
            });
            sync();
            for (String name : List.of("wl_compositor", "xdg_wm_base", "wl_shm")) {
                if (global(name).address() == 0)
                    throw new IllegalStateException("Missing " + name);
            }
            seat = new WaylandSeat(this);
            data = new WaylandDataDevice(this);
            sync();
        } catch (Throwable failure) {
            if (connected.address() != 0)
                disconnect(connected);
            presentations.close();
            transfers.close();
            arena.close();
            throw new IllegalStateException("Cannot initialize Wayland", failure);
        }
    }

    /// Binds supported versions only.
    private void bind(MemorySegment registry, int id, String name, int available) {
        int max = switch (name) {
            case "wl_compositor" -> 6;
            case "wl_subcompositor", "xdg_toplevel_icon_manager_v1" -> 1;
            case "wl_seat" -> 7;
            case "xdg_wm_base", "wl_data_device_manager" -> 3;
            case "wl_output" -> 4;
            case "xdg_activation_v1", "ext_background_effect_manager_v1", "wl_shm", "wp_fractional_scale_manager_v1",
                    "wp_viewporter",
                    "zwp_text_input_manager_v3", "wp_cursor_shape_manager_v1", "zxdg_decoration_manager_v1" ->
                1;
            default -> 0;
        };
        if (max == 0 || globals.containsKey(name))
            return;
        int version = Math.min(max, available);
        var proxy = send(registry, 0, name, version, 0, id, name, version, NULL);
        if (name.equals("wl_output")) {
            monitors.put(id, proxy);
            outputs.put(proxy.address(), 1);
            var output = new WaylandOutput(id);
            listen(proxy, (op, a) -> {
                output.event(op, a);
                if (op == 2 || version == 1 && op == 1) {
                    @Nullable
                    var info = output.info();
                    if (info != null) {
                        descriptions.put(id, info);
                        topology.update(descriptions.values());
                    }
                }
                if (op == 3) {
                    outputs.put(proxy.address(), number(a, 0));
                    for (var surface : List.copyOf(surfaces.values()))
                        surface.rescale();
                }
            });
        } else {
            globals.put(name, proxy);
            if (name.equals("ext_background_effect_manager_v1"))
                listen(proxy, (op, a) -> blurAvailable = (number(a, 0) & 1) != 0);
            // Glass provides one raster size regardless of the compositor's preferred sizes.
            if (name.equals("xdg_toplevel_icon_manager_v1"))
                listen(proxy, (op, a) -> {
                });
            if (name.equals("xdg_wm_base"))
                listen(proxy, (op, a) -> request(proxy, 3, number(a, 0)));
        }
    }

    /// Optional global or a null pointer.
    MemorySegment global(String name) {
        return globals.getOrDefault(name, NULL);
    }

    /// Protocol version inherited by new child proxies.
    int version(MemorySegment proxy) {
        return versions.getOrDefault(proxy.address(), 1);
    }

    /// Reads a signed or unsigned integer argument.
    static int number(MemorySegment args, int index) {
        return args.get(JAVA_INT, index * 8L);
    }

    /// Reads an object argument.
    static MemorySegment object(MemorySegment args, int index) {
        return args.getAtIndex(ADDRESS, index);
    }

    /// Reads a non-null protocol string.
    static String string(MemorySegment args, int index) {
        return object(args, index).reinterpret(Integer.MAX_VALUE).getString(0);
    }

    /// Handles all callbacks without unwinding through native frames.
    private int route(MemorySegment impl, MemorySegment target, int opcode, MemorySegment message, MemorySegment args) {
        try {
            @Nullable
            var listener = listeners.get(target.address());
            if (listener != null)
                listener.event(opcode, args.address() == 0 ? NULL : args.reinterpret(8 * 16));
        } catch (Throwable error) {
            try {
                loop.report(error);
            } catch (Throwable ignored) {
                /* Native boundary. */ }
        }
        return 0;
    }

    /// Associates a dispatcher with a newly constructed proxy.
    void listen(MemorySegment proxy, Listener listener) {
        versions.putIfAbsent(proxy.address(), 1);
        if (listeners.put(proxy.address(), listener) == null) {
            check(client.i("wl_proxy_add_dispatcher", proxy, stub, stub, NULL));
        }
    }

    /// Constructs a proxy with new_id as the first argument.
    MemorySegment create(MemorySegment owner, int op, String type, Object... args) {
        Object[] slots = new Object[args.length + 1];
        slots[0] = NULL;
        System.arraycopy(args, 0, slots, 1, args.length);
        return send(owner, op, type, version(owner), 0, slots);
    }

    /// Marshals a request without a return proxy.
    void request(MemorySegment owner, int op, Object... args) {
        send(owner, op, "", version(owner), 0, args);
    }

    /// Sends the destructor and invalidates the local listener.
    void destroy(MemorySegment owner, int op) {
        if (owner.address() == 0)
            return;
        listeners.remove(owner.address());
        send(owner, op, "", version(owner), 1);
        versions.remove(owner.address());
    }

    /// Uses wl_argument slots on both AArch64 and x86-64.
    private MemorySegment send(MemorySegment owner, int opcode, String type, int version, int flags, Object... args) {
        try (var scratch = Arena.ofConfined()) {
            var slots = scratch.allocate(8L * Math.max(1, args.length), 8);
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case Integer n -> slots.set(JAVA_INT, 8L * i, n);
                    case MemorySegment p -> slots.setAtIndex(ADDRESS, i, p);
                    case String s -> slots.setAtIndex(ADDRESS, i, scratch.allocateFrom(s));
                    default -> throw new IllegalArgumentException("Invalid Wayland argument");
                }
            }
            var proxy = client.p("wl_proxy_marshal_array_flags", owner, opcode,
                    type.isEmpty() ? NULL : defs.address(type), version, flags, slots);
            if (!type.isEmpty()) {
                if (proxy.address() == 0)
                    throw new IllegalStateException("Cannot create " + type);
                versions.put(proxy.address(), version);
            }
            return proxy;
        }
    }

    /// Converts negative results to display failure.
    private static void check(int result) {
        if (result < 0)
            throw new IllegalStateException("Wayland display failure");
    }

    /// Synchronizes the initial configuration before creating a swapchain.
    void sync() {
        check(client.i("wl_display_roundtrip", display));
    }

    // Dispatching the default queue here can hide a popup before Glass finishes showing it.
    void configure(WaylandSurface target) {
        var queue = client.p("wl_display_create_queue", display);
        if (queue.address() == 0)
            throw new IllegalStateException("Cannot allocate Wayland configure queue");
        try {
            client.v("wl_proxy_set_queue", target.shell, queue);
            client.v("wl_proxy_set_queue", target.role, queue);
            request(target.surface, 6);
            check(client.i("wl_display_roundtrip_queue", display, queue));
            if (!target.configured)
                check(client.i("wl_display_roundtrip_queue", display, queue));
        } finally {
            client.v("wl_proxy_set_queue", target.role, NULL);
            client.v("wl_proxy_set_queue", target.shell, NULL);
            client.v("wl_event_queue_destroy", queue);
        }
    }

    /// Top-level xdg surface.
    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        return new WaylandWindowSurface(this, descriptor);
    }

    /// Display poll descriptor.
    @Override
    public int fd() {
        return client.i("wl_display_get_fd", display);
    }

    /// Drains the queue before entering the read section.
    @Override
    public boolean prepare() {
        while (client.i("wl_display_prepare_read", display) != 0)
            check(client.i("wl_display_dispatch_pending", display));
        if (client.i("wl_display_flush", display) >= 0)
            return false;
        if (XDGCall.errno() == UnixABI.current().eagain())
            return true;
        client.v("wl_display_cancel_read", display);
        throw new IllegalStateException("Wayland flush failed");
    }

    /// Always pairs prepare_read with either read_events or cancel_read.
    @Override
    public void dispatch(boolean readable, boolean writable) {
        if (readable)
            check(client.i("wl_display_read_events", display));
        else
            client.v("wl_display_cancel_read", display);
        check(client.i("wl_display_dispatch_pending", display));
    }

    @Override
    public int startDrag(DataTransfer value, int actions) {
        return data.startDrag(value, actions);
    }

    /// Publishes the current selection.
    @Override
    public void write(DataTransfer value) {
        data.write(value);
    }

    /// Receives asynchronous selection data.
    @Override
    public CompletableFuture<DataTransfer> readAsync() {
        return data.readAsync();
    }

    /// Tests the current offer.
    @Override
    public boolean hasFormat(String mime) {
        return data.hasFormat(mime);
    }

    /// Destroys retained registry proxies before dropping the display.
    private void disconnect(MemorySegment connection) {
        for (long proxy : versions.keySet()) {
            if (proxy != connection.address())
                client.v("wl_proxy_destroy", MemorySegment.ofAddress(proxy));
        }
        lease.close();
    }

    /// Stops transfers before releasing protocol memory.
    @Override
    public void close() {
        data.setChangeListener(null);
        closing = true;
        @Nullable
        RuntimeException first = null;
        try (arena) {
            // The seat's cursor theme still owns a wl_surface and buffers on this display.
            try (transfers; presentations; seat) {
                for (var surface : List.copyOf(surfaces.values()).reversed()) {
                    try {
                        surface.close();
                    } catch (RuntimeException failure) {
                        if (first == null)
                            first = failure;
                        else
                            first.addSuppressed(failure);
                    }
                }
            } finally {
                disconnect(display);
            }
        }
        if (first != null)
            throw first;
    }

    /// Observes changes from the native selection owner.
    @Override
    public void setChangeListener(@Nullable Runnable listener) {
        data.setChangeListener(listener);
    }
}
