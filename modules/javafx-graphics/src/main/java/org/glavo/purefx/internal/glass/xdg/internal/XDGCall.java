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

import org.glavo.purefx.internal.ffi.NativeLibraries;
import org.glavo.purefx.internal.ffi.UnixABI;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// LP64 downcalls. Signatures use the return type followed by fixed argument types.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class XDGCall {
    /// Library scoped to the owning display.
    private final SymbolLookup lookup;

    /// ABI contract by symbol.
    private final @Unmodifiable Map<String, String> signatures;

    /// Lazy optional symbols permit older system libraries.
    private final Map<String, MethodHandle> handles = new ConcurrentHashMap<>();

    /// Binds only on a supported host.
    private XDGCall(SymbolLookup lookup, Map<String, String> signatures) {
        this.lookup = lookup;
        this.signatures = Map.copyOf(signatures);
    }

    /// Process ABI, independent of the vendor libc soname.
    public static XDGCall libc(Map<String, String> signatures) {
        var functions = new HashMap<>(signatures);
        if (functions.containsKey("poll") && UnixABI.current().poll().countBytes() == 4)
            functions.put("poll", "ipii");
        if (functions.containsKey("shm_open") && UnixABI.current().sharedMemory().modeBytes() == 2)
            functions.put("shm_open", "ipis");
        if (functions.containsKey("shmget") && UnixABI.current().systemV().orElseThrow().keyBytes() == 8)
            functions.put("shmget", "illi");
        return new XDGCall(Linker.nativeLinker().defaultLookup(), functions);
    }

    /// Returns the desktop user's real UID for EXTERNAL authentication.
    public static int uid() {
        return libc(Map.of("getuid", "i")).i("getuid");
    }

    /// Opens the first installed ABI, preferring versioned shared objects.
    public static XDGCall loadAny(Arena arena, List<String> candidates, Map<String, String> signatures) {
        return new XDGCall(NativeLibraries.load(arena, candidates), signatures);
    }

    /// Allocates a close-on-exec pipe or releases both ends on error.
    public boolean pipe(MemorySegment pair) {
        var flags = UnixABI.current().descriptors();
        if (i("pipe", pair) != 0)
            return false;
        int reader = pair.get(JAVA_INT, 0), writer = pair.get(JAVA_INT, 4);
        boolean ready = false;
        try {
            ready = i("fcntl", reader, flags.setFD(), flags.closeOnExec()) >= 0
                    && i("fcntl", writer, flags.setFD(), flags.closeOnExec()) >= 0;
            return ready;
        } finally {
            if (!ready) {
                i("close", reader);
                i("close", writer);
            }
        }
    }

    /// Isolated native storage for simultaneous readers and writers.
    private static final ThreadLocal<MemorySegment> STATE = ThreadLocal.withInitial(
            () -> Arena.ofAuto().allocate(Linker.Option.captureStateLayout()));

    /// POSIX errno captured atomically with the previous fallible call.
    public static int errno() {
        return STATE.get().get(JAVA_INT, Linker.Option.captureStateLayout().byteOffset(
                MemoryLayout.PathElement.groupElement("errno")));
    }

    /// Functions whose errors distinguish retry from disconnect.
    private static boolean capture(String name) {
        return switch (name) {
            case "poll", "read", "write", "wl_display_flush" -> true;
            default -> false;
        };
    }

    /// Looks up an optional export.
    public @Nullable MemorySegment find(String name) {
        return lookup.find(name).orElse(null);
    }

    public boolean hasFunctions(String... names) {
        for (String name : names) {
            if (find(name) == null)
                return false;
        }
        return true;
    }

    /// Maps signed and unsigned arguments to identical ABI widths.
    private static MemoryLayout layout(int code) {
        return switch (code) {
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            case 's' -> JAVA_SHORT;
            case 'b' -> JAVA_BYTE;
            case 'p' -> ADDRESS;
            default -> throw new IllegalArgumentException("Unknown ABI type " + code);
        };
    }

    /// Builds the descriptor used by both native calls and callbacks.
    public static FunctionDescriptor descriptor(String signature) {
        var args = signature.chars().skip(1).mapToObj(XDGCall::layout).toArray(MemoryLayout[]::new);
        return signature.charAt(0) == 'v' ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(signature.charAt(0)), args);
    }

    /// Resolves an exported function with a declared signature.
    private MethodHandle bind(String symbol) {
        return adapt(link(symbol));
    }

    /// Binds a native function without a generic call adapter.
    private MethodHandle link(String symbol) {
        return Linker.nativeLinker().downcallHandle(lookup.find(symbol).orElseThrow(
                () -> new UnsupportedOperationException("Missing function " + symbol)),
                descriptor(Objects.requireNonNull(signatures.get(symbol), symbol)),
                capture(symbol) ? new Linker.Option[] { Linker.Option.captureCallState("errno") }
                        : (symbol.equals("fcntl") || symbol.equals("ioctl") || symbol.equals("open"))
                                ? new Linker.Option[] { Linker.Option.firstVariadicArg(2) }
                                : new Linker.Option[0]);
    }

    /// Narrows protocol integers to the declared C parameter widths.
    private @Nullable Object invoke(String symbol, Object[] args) {
        var call = handles.computeIfAbsent(symbol, this::bind);
        String sig = signatures.get(symbol);
        for (int n = 0; n < args.length; n++) {
            if (args[n] instanceof Number number) {
                switch (sig.charAt(n + 1)) {
                    case 'b' -> args[n] = number.byteValue();
                    case 's' -> args[n] = number.shortValue();
                    case 'i' -> args[n] = number.intValue();
                    case 'l' -> args[n] = number.longValue();
                    default -> throw new IllegalArgumentException("Expected address in " + symbol);
                }
            }
        }
        try {
            if (capture(symbol)) {
                var captured = new Object[args.length + 1];
                captured[0] = STATE.get();
                System.arraycopy(args, 0, captured, 1, args.length);
                return (Object) call.invokeExact(captured);
            }
            return (Object) call.invokeExact(args);
        } catch (Throwable ex) {
            throw new IllegalStateException("Native invocation failed: " + symbol, ex);
        }
    }

    /// Calls an integer function.
    public int i(String symbol, Object... args) {
        return ((Number) invoke(symbol, args)).intValue();
    }

    /// Calls a long function.
    public long l(String symbol, Object... args) {
        return (long) invoke(symbol, args);
    }

    /// Calls a pointer function.
    public MemorySegment p(String symbol, Object... args) {
        return (MemorySegment) invoke(symbol, args);
    }

    /// Calls a void function.
    public void v(String symbol, Object... args) {
        invoke(symbol, args);
    }

    /// Adapts heterogeneous ABI signatures once during symbol resolution.
    private static java.lang.invoke.MethodHandle adapt(java.lang.invoke.MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(java.lang.invoke.MethodType.methodType(Object.class, Object[].class));
    }

    /// Poll and wake pipe functions stay monomorphic after the first event-loop turn.
    private final Map<String, MethodHandle> direct = new ConcurrentHashMap<>();

    /// Resolves only when the symbol is first used.
    private MethodHandle exact(String name) {
        var handle = direct.get(name);
        return handle != null ? handle : direct.computeIfAbsent(name, this::link);
    }

    /// Waits for input or output on the entire descriptor array.
    public int poll(PollFDs fds, int timeout) {
        var descriptors = fds.data();
        int count = fds.count();
        try {
            var method = exact("poll");
            if ("ipii".equals(signatures.get("poll"))) {
                return (int) method.invokeExact(STATE.get(), descriptors, count, timeout);
            }
            return (int) method.invokeExact(STATE.get(), descriptors, (long) count, timeout);
        } catch (Throwable failure) {
            throw new IllegalStateException("poll", failure);
        }
    }

    /// Reads or writes a wakeup without allocating argument arrays.
    long transfer(String name, int fd, MemorySegment data, long size) {
        try {
            return (long) exact(name).invokeExact(STATE.get(), fd, data, size);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }
}
