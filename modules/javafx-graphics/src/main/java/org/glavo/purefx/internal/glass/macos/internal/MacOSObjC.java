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

package org.glavo.purefx.internal.glass.macos.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.lang.invoke.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import static java.lang.foreign.ValueLayout.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.*;

/// Fixed LP64 signatures. The main-thread probe does not load AppKit.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class MacOSObjC {
    /// Absolute framework symbols with their result and parameter types.
    private static final @Unmodifiable Map<String, String> FUNCTIONS = Map.ofEntries(
            Map.entry("objc_getClass", "pp"),
            Map.entry("sel_registerName", "pp"), Map.entry("objc_allocateClassPair", "pppl"),
            Map.entry("class_addMethod", "bpppp"), Map.entry("objc_registerClassPair", "vp"),
            Map.entry("objc_getProtocol", "pp"), Map.entry("class_addProtocol", "bpp"),
            Map.entry("objc_autoreleasePoolPush", "p"), Map.entry("objc_autoreleasePoolPop", "vp"),
            Map.entry("CGColorSpaceCreateDeviceRGB", "p"), Map.entry("CGColorSpaceRelease", "vp"),
            Map.entry("CFDataCreate", "pppl"), Map.entry("CFRelease", "vp"),
            Map.entry("CGDataProviderCreateWithCFData", "pp"), Map.entry("CGDataProviderRelease", "vp"),
            Map.entry("CGEventCreate", "pp"), Map.entry("CGEventGetLocation", "Pp"),
            Map.entry("CGEventCreateKeyboardEvent", "ppsb"), Map.entry("CGEventCreateMouseEvent", "ppiPi"),
            Map.entry("CGEventCreateScrollWheelEvent", "ppiii"), Map.entry("CGEventPost", "vip"),
            Map.entry("CGEventSetFlags", "vpl"), Map.entry("CGPreflightPostEventAccess", "b"),
            Map.entry("CGDisplayCreateImage", "pi"), Map.entry("CGWindowListCreateImage", "pRiii"),
            Map.entry("CGPreflightScreenCaptureAccess", "b"),
            Map.entry("CGImageGetWidth", "lp"), Map.entry("CGImageGetHeight", "lp"),
            Map.entry("CGBitmapContextCreate", "ppllllpi"), Map.entry("CGContextDrawImage", "vpRp"),
            Map.entry("CGContextRelease", "vp"),
            Map.entry("CGImageCreate", "plllllpippbi"), Map.entry("CGImageRelease", "vp"),
            Map.entry("NSAccessibilityPostNotification", "vpp"));
    /// Objective-C signatures omit self and _cmd.
    private static final @Unmodifiable List<String> MESSAGES = List.of(
            "f", "p", "pp", "ppp", "pppp", "ppl", "pl", "pd", "pR", "pRllb", "plppb", "plPldlpsll",
            "l", "ll", "s", "d", "b", "bp", "bpp", "v", "vp", "vpp", "vppp", "vpppp", "vl", "vd", "vb", "vpb",
            "vpl", "vpi", "vP", "vRp", "vR", "vRb", "P", "PP", "PPp", "R", "RR", "RRp", "V", "bl", "pRlpp", "ppP");
    /// Callback signatures include implicit parameters.
    private static final @Unmodifiable List<String> CALLBACKS = List.of(
            "lpppl", "vpppPl", "bpp", "bppp", "vpp", "vppp", "ppp", "pppP", "pppl", "lppp", "lppP",
            "vpppNN", "vpppN", "Npp", "RppNp", "pppNp", "vppb", "vpl", "ppppll", "Rpp", "vp");

    /// Static bridge only.
    private MacOSObjC() {}

    /// Native type for one signature character.
    private static MemoryLayout layout(char c) {
        return switch (c) {
            case 'p' -> ADDRESS;
            case 'l' -> JAVA_LONG;
            case 'b' -> JAVA_BYTE;
            case 's' -> JAVA_SHORT;
            case 'i' -> JAVA_INT;
            case 'f' -> JAVA_FLOAT;
            case 'd' -> JAVA_DOUBLE;
            case 'P' -> POINT;
            case 'R' -> RECT;
            case 'N' -> RANGE;
            case 'V' -> MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG);
            default -> throw new IllegalArgumentException("Unknown ABI code " + c);
        };
    }

    /// Inserts receiver and selector for messages.
    private static String full(String code) {
        return code.charAt(0) + "pp" + code.substring(1);
    }

    /// Fixed non-variadic ABI.
    private static FunctionDescriptor descriptor(String code) {
        var args = code.substring(1).chars().mapToObj(c -> layout((char) c)).toArray(MemoryLayout[]::new);
        return code.startsWith("v") ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    private static final class MainThread {
        static final Linker LINKER = Linker.nativeLinker();
        static final MethodHandle CHECK = LINKER.downcallHandle(
                LINKER.defaultLookup().find("pthread_main_np").orElseThrow(), descriptor("i"));
    }

    public static boolean mainThread() {
        try {
            return (int) MainThread.CHECK.invokeExact() != 0;
        } catch (Throwable failure) {
            throw new IllegalStateException("Cannot verify the AppKit thread", failure);
        }
    }

    /// The JVM launcher pumps CoreFoundation on thread zero. A source avoids
    /// monopolizing the main dispatch queue while the nested Glass loop runs.
    private static final class Bootstrap {
        static final SymbolLookup CF = SymbolLookup.libraryLookup(
                "/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", Arena.global());
        static final MethodHandle MAIN = link("CFRunLoopGetMain", "p");
        static final MethodHandle CREATE = link("CFRunLoopSourceCreate", "pplp");
        static final MethodHandle ADD = link("CFRunLoopAddSource", "vppp");
        static final MethodHandle SIGNAL = link("CFRunLoopSourceSignal", "vp");
        static final MethodHandle WAKE = link("CFRunLoopWakeUp", "vp");
        static final MethodHandle INVALIDATE = link("CFRunLoopSourceInvalidate", "vp");
        static final MethodHandle RELEASE = link("CFRelease", "vp");
        static final MemorySegment MODE = CF.find("kCFRunLoopDefaultMode").orElseThrow()
                .reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
        static final MemorySegment PERFORM = stub("vp", _ -> {
            take().run();
            return NULL;
        });
        private static @Nullable Runnable pending;
        private static MemorySegment source = NULL;

        private static MethodHandle link(String name, String code) {
            return MainThread.LINKER.downcallHandle(CF.find(name).orElseThrow(), descriptor(code));
        }

        static synchronized void enqueue(Runnable task) {
            if (pending != null)
                throw new IllegalStateException("Glass launch already pending");
            try (var arena = Arena.ofConfined()) {
                // CFRunLoopSourceContext version 0 copies ten LP64 fields.
                var context = arena.allocate(80, 8);
                context.set(ADDRESS, 72, PERFORM);
                var loop = (MemorySegment) MAIN.invokeExact();
                source = (MemorySegment) CREATE.invokeExact(NULL, 0L, context);
                if (source.address() == 0)
                    throw new IllegalStateException("Cannot create AppKit launch source");
                pending = task;
                ADD.invokeExact(loop, source, MODE);
                SIGNAL.invokeExact(source);
                WAKE.invokeExact(loop);
            } catch (Throwable failure) {
                release();
                throw new IllegalStateException("Cannot schedule AppKit launch", failure);
            }
        }

        private static synchronized Runnable take() {
            var task = Objects.requireNonNull(pending);
            release();
            return task;
        }

        private static void release() {
            pending = null;
            if (source.address() == 0)
                return;
            try {
                INVALIDATE.invokeExact(source);
                RELEASE.invokeExact(source);
            } catch (Throwable failure) {
                throw new IllegalStateException("Cannot retire launch source", failure);
            } finally {
                source = NULL;
            }
        }
    }

    public static void dispatchToMain(Runnable task) {
        Bootstrap.enqueue(Objects.requireNonNull(task));
    }

    /// System V AMD64 returns float and double in SSE registers. Only
    /// aggregates larger than two eightbytes need the indirect entry point.
    public static String messenger(String architecture, String code) {
        boolean intel = architecture.equals("amd64") || architecture.equals("x86_64");
        var result = descriptor(full(code)).returnLayout().orElse(null);
        return intel && result instanceof GroupLayout group && group.byteSize() > 16
                ? "objc_msgSend_stret"
                : "objc_msgSend";
    }

    /// Process lifetime matches runtime-registered classes.
    @NotNullByDefault
    private static final class Native {
        /// Fixed downcalls.
        static final Map<String, MethodHandle> HANDLES = new HashMap<>();

        /// Selector table.
        static final Map<String, MemorySegment> SELECTORS = new ConcurrentHashMap<>();

        /// Objective-C class cache.
        static final Map<String, MemorySegment> CLASSES = new ConcurrentHashMap<>();

        /// Loaded system exports.
        static final SymbolLookup SYMBOLS;

        /// Exact handles for fixed message overloads.
        static final java.util.Map<String, java.lang.invoke.MethodHandle> EXACT = new java.util.HashMap<>();
        static {
            var linker = Linker.nativeLinker();
            var symbols = linker.defaultLookup()
                    .or(SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", Arena.global()));
            for (var name : List.of("Foundation", "CoreGraphics", "CoreFoundation", "QuartzCore", "AppKit"))
                symbols = symbols.or(SymbolLookup.libraryLookup("/System/Library/Frameworks/" + name
                        + ".framework/" + name, Arena.global()));
            SYMBOLS = symbols;
            FUNCTIONS.forEach((name, code) -> {
                if (name.equals("CGDisplayCreateImage") || name.equals("CGWindowListCreateImage")
                        || name.equals("CGPreflightScreenCaptureAccess") || name.equals("CGPreflightPostEventAccess")) {
                    SYMBOLS.find(name)
                            .ifPresent(address -> HANDLES.put(name, linker.downcallHandle(address, descriptor(code))));
                } else if (name.equals("CGEventCreateScrollWheelEvent")) {
                    HANDLES.put(name, linker.downcallHandle(symbol(name), descriptor(code),
                            Linker.Option.firstVariadicArg(4)));
                } else
                    HANDLES.put(name, linker.downcallHandle(symbol(name), descriptor(code)));
            });
            String architecture = System.getProperty("os.arch");
            for (var code : MESSAGES) {
                var fd = descriptor(full(code));
                var address = symbol(messenger(architecture, code));
                HANDLES.put(code, linker.downcallHandle(address, fd));
            }
            EXACT.putAll(HANDLES);
            HANDLES.replaceAll((key, handle) -> adapt(handle));
        }
    }

    /// Tests for an optional native entry point.
    public static boolean available(String name) {
        return Native.HANDLES.containsKey(name);
    }

    /// Required native symbol.
    public static MemorySegment symbol(String name) {
        return Native.SYMBOLS.find(name).orElseThrow();
    }

    /// Dispatches a prelinked fixed signature.
    public static Object call(String name, Object... args) {
        try {
            var method = Objects.requireNonNull(Native.HANDLES.get(name), name);
            return Objects.requireNonNullElse((Object) method.invokeExact(args), NULL);
        } catch (Throwable failure) {
            throw new IllegalStateException("AppKit call failed: " + name, failure);
        }
    }

    /// Looks up a class, protocol or selector.
    public static MemorySegment lookup(String function, String name) {
        try (var a = Arena.ofConfined()) {
            return (MemorySegment) call(function, a.allocateFrom(name));
        }
    }

    /// Objective-C class.
    public static MemorySegment cls(String name) {
        var cached = Native.CLASSES.get(name);
        if (cached != null)
            return cached;
        var resolved = lookup("objc_getClass", name);
        if (resolved.address() != 0)
            Native.CLASSES.putIfAbsent(name, resolved);
        return resolved;
    }

    /// Interned selector.
    public static MemorySegment sel(String name) {
        return Native.SELECTORS.computeIfAbsent(name, n -> lookup("sel_registerName", n));
    }

    /// Tests an optional selector without sending messages to a missing receiver.
    public static boolean responds(MemorySegment receiver, String selectorName) {
        return receiver.address() != 0 && (byte) msg("bp", receiver, "respondsToSelector:", sel(selectorName)) != 0;
    }

    /// Dispatches a typed message including optional aggregate result storage.
    public static Object msg(String code, MemorySegment receiver, String name, Object... args) {
        int n = code.startsWith("R") || code.startsWith("P") || code.startsWith("V") ? 1 : 0;
        var values = new Object[args.length + 2];
        if (n == 1)
            values[0] = args[0];
        values[n] = receiver;
        values[n + 1] = sel(name);
        System.arraycopy(args, n, values, n + 2, args.length - n);
        return call(code, values);
    }

    /// Pointer-only arguments and pointer result.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment... args) {
        return (MemorySegment) msg("p".repeat(args.length + 1), receiver, name, (Object[]) args);
    }

    /// Pointer-only arguments without result.
    public static void send(MemorySegment receiver, String name, MemorySegment... args) {
        msg("v" + "p".repeat(args.length), receiver, name, (Object[]) args);
    }

    /// Temporary NSString.
    public static MemorySegment str(String text) {
        try (var a = Arena.ofConfined()) {
            return ptr(cls("NSString"), "stringWithUTF8String:", a.allocateFrom(text));
        }
    }

    /// Copies a borrowed NSString.
    public static String text(MemorySegment value) {
        if (value.address() == 0)
            return "";
        long bytes = (long) msg("ll", value, "lengthOfBytesUsingEncoding:", 4L);
        return ptr(value, "UTF8String").reinterpret(bytes + 1).getString(0);
    }

    /// Opens a thread-local autorelease scope.
    public static Pool pool() {
        return new Pool((MemorySegment) call("objc_autoreleasePoolPush"));
    }

    /// Drains on the creating thread.
    @NotNullByDefault
    public record Pool(MemorySegment token) implements AutoCloseable {
        /// Ends this scope.
        @Override
        public void close() {
            call("objc_autoreleasePoolPop", token);
        }
    }

    /// Callback body with native carrier arguments.
    @FunctionalInterface
    @NotNullByDefault
    public interface Callback {
        /// Returns the expected carrier or NULL for void.
        Object run(Object[] args);
    }

    /// Registered Objective-C methods remain callable for the life of their classes.
    public static MemorySegment stub(String signature, Callback callback) {
        return Linker.nativeLinker().upcallStub(callbackHandle(signature, callback), descriptor(signature),
                Arena.global());
    }

    /// Converts failures, including invalid return carriers, to an ABI-safe zero.
    public static MethodHandle callbackHandle(String signature, Callback callback) {
        if (!CALLBACKS.contains(signature))
            throw new IllegalArgumentException(signature);
        var fd = descriptor(signature);
        try {
            var handle = MethodHandles.lookup().findVirtual(Callback.class, "run",
                    MethodType.methodType(Object.class, Object[].class)).bindTo(callback)
                    .asCollector(Object[].class, signature.length() - 1).asType(fd.toMethodType());
            Object fallback = switch (signature.charAt(0)) {
                case 'b' -> (byte) 0;
                case 'l' -> 0L;
                case 'R', 'N' -> Arena.global().allocate(fd.returnLayout().orElseThrow());
                default -> NULL;
            };
            var report = MethodHandles.lookup().findStatic(MacOSObjC.class, "failedCallback",
                    MethodType.methodType(Object.class, Object.class, Throwable.class))
                    .bindTo(fallback).asType(MethodType.methodType(handle.type().returnType(), Throwable.class));
            return MethodHandles.catchException(handle, Throwable.class, report);
        } catch (NoSuchMethodException | IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static Object failedCallback(Object fallback, Throwable failure) {
        try {
            var thread = Thread.currentThread();
            thread.getUncaughtExceptionHandler().uncaughtException(thread, failure);
        } catch (Throwable ignored) {
            // Diagnostic handlers must never unwind across a native callback.
        }
        return fallback;
    }

    /// Reads the framework's exported NSString rather than assuming its value matches the symbol.
    public static MemorySegment notificationName(String name) {
        return Native.SYMBOLS.find(name).map(address -> address.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0))
                .orElseGet(() -> str(name));
    }

    /// Single-precision Objective-C property.
    public static float floatVal(MemorySegment receiver, String selector) {
        return (float) msg("f", receiver, selector);
    }

    /// Adapts heterogeneous ABI signatures once during symbol resolution.
    private static java.lang.invoke.MethodHandle adapt(java.lang.invoke.MethodHandle handle) {
        return handle.asSpreader(Object[].class, handle.type().parameterCount())
                .asType(java.lang.invoke.MethodType.methodType(Object.class, Object[].class));
    }

    /// Direct Objective-C message with ABI p.
    public static MemorySegment ptr(MemorySegment receiver, String name) {
        try {
            return (MemorySegment) Native.EXACT.get("p").invokeExact(receiver, sel(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pp.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0) {
        try {
            return (MemorySegment) Native.EXACT.get("pp").invokeExact(receiver, sel(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI ppp.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1) {
        try {
            return (MemorySegment) Native.EXACT.get("ppp").invokeExact(receiver, sel(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI pppp.
    public static MemorySegment ptr(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1,
            MemorySegment a2) {
        try {
            return (MemorySegment) Native.EXACT.get("pppp").invokeExact(receiver, sel(name), a0, a1, a2);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI v.
    public static void send(MemorySegment receiver, String name) {
        try {
            Native.EXACT.get("v").invokeExact(receiver, sel(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vp.
    public static void send(MemorySegment receiver, String name, MemorySegment a0) {
        try {
            Native.EXACT.get("vp").invokeExact(receiver, sel(name), a0);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vpp.
    public static void send(MemorySegment receiver, String name, MemorySegment a0, MemorySegment a1) {
        try {
            Native.EXACT.get("vpp").invokeExact(receiver, sel(name), a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI l.
    public static long number(MemorySegment receiver, String name) {
        try {
            return (long) Native.EXACT.get("l").invokeExact(receiver, sel(name));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI b.
    public static boolean flag(MemorySegment receiver, String name) {
        try {
            return (byte) Native.EXACT.get("b").invokeExact(receiver, sel(name)) != 0;
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vb.
    public static void set(MemorySegment receiver, String name, boolean a0) {
        try {
            Native.EXACT.get("vb").invokeExact(receiver, sel(name), (byte) (a0 ? 1 : 0));
        } catch (Throwable failure) {
            throw new IllegalStateException(name, failure);
        }
    }

    /// Direct Objective-C message with ABI vp using a pre-resolved selector.
    public static void sendSel(MemorySegment receiver, MemorySegment selector, MemorySegment a0) {
        try {
            Native.EXACT.get("vp").invokeExact(receiver, selector, a0);
        } catch (Throwable failure) {
            throw new IllegalStateException("vp", failure);
        }
    }

    /// Direct Objective-C message with ABI vl using a pre-resolved selector.
    public static void sendSel(MemorySegment receiver, MemorySegment selector, long a0) {
        try {
            Native.EXACT.get("vl").invokeExact(receiver, selector, a0);
        } catch (Throwable failure) {
            throw new IllegalStateException("vl", failure);
        }
    }

    /// Direct Objective-C message with ABI vpl using a pre-resolved selector.
    public static void sendSel(MemorySegment receiver, MemorySegment selector, MemorySegment a0, long a1) {
        try {
            Native.EXACT.get("vpl").invokeExact(receiver, selector, a0, a1);
        } catch (Throwable failure) {
            throw new IllegalStateException("vpl", failure);
        }
    }

    /// Direct Objective-C message with ABI pl using a pre-resolved selector.
    public static MemorySegment ptrSel(MemorySegment receiver, MemorySegment selector, long a0) {
        try {
            return (MemorySegment) Native.EXACT.get("pl").invokeExact(receiver, selector, a0);
        } catch (Throwable failure) {
            throw new IllegalStateException("pl", failure);
        }
    }
}
