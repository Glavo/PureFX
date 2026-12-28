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

package org.glavo.purefx.internal.media.system;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.GroupLayout;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Closed set of native media ABIs, centralized downcall/upcall linker hub, and GraalVM metadata generator.
@SuppressWarnings("restricted")
public final class MediaSystemABI {
    /// CMTime (24 bytes): value (int64), timescale (int32), flags (uint32), epoch (int64).
    public static final GroupLayout CM_TIME_LAYOUT = MemoryLayout.structLayout(
            JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG);
    /// CMTimeRange (48 bytes): start (CMTime), duration (CMTime).
    public static final GroupLayout CM_TIME_RANGE_LAYOUT = MemoryLayout.structLayout(
            CM_TIME_LAYOUT, CM_TIME_LAYOUT);
    /// CGSize (16 bytes): width (double), height (double).
    public static final GroupLayout CG_SIZE_LAYOUT = MemoryLayout.structLayout(
            JAVA_DOUBLE, JAVA_DOUBLE);

    /// Registered downcall signatures (must match every call/callStdcall signature used in media.system).
    private static final List<String> DOWN = List.of(
            "bpp", "bppp", "dT", "fpp",
            "i", "ii", "iii", "iilp", "ip", "ipb", "ipi", "ipii", "ipiiiiii", "ipiipppp",
            "ipiil", "ipiillpp", "ipiip", "ipip", "ipipp", "ipippp", "ipipppi",
            "iplppp", "ipp", "ippi", "ippii", "ippip", "ippipp", "ipplp",
            "ippp", "ipppip", "ipppl", "ipppp", "ipppppip",
            "lipl", "lp", "lpp", "lppl",
            "p", "pp", "ppi", "ppip", "ppl", "ppp", "pppb", "pppi", "pppipppppp", "pppl", "pppp", "ppppp",
            "RTT", "Spp", "Tdi", "Tp", "Tpp",
            "v", "vp", "vpp", "vppp", "vpppp", "vppR");

    /// Registered variadic downcall signatures mapped to their firstVariadicArg index.
    private static final Map<String, Integer> VARIADIC_DOWN = Map.of("vpppp", 2);

    /// Registered callback signatures.
    private static final List<String> UP = List.of(
            "vppp");

    private static final Set<String> DOWN_SET = Set.copyOf(DOWN);
    private static final Set<String> UP_SET = Set.copyOf(UP);

    private static final boolean X86 = ADDRESS.byteSize() == 4;
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final boolean MACOS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    private static final Linker.Option[] WIN_OPTIONS = resolveWindowsOptions();

    private static final Map<String, MethodHandle> EXACT_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, MethodHandle> SPREAD_CACHE = new ConcurrentHashMap<>();

    private MediaSystemABI() {}

    public static boolean isWindows() {
        return WINDOWS;
    }

    public static boolean isMacOS() {
        return MACOS;
    }

    public static boolean isLinuxOrBSD() {
        return !WINDOWS && !MACOS;
    }

    /// Whether Windows stdcall calls can be linked safely on this JVM (always true on 64-bit).
    public static boolean isWindowsABISupported() {
        return !WINDOWS || WIN_OPTIONS != null;
    }

    private static Linker.Option[] resolveWindowsOptions() {
        if (!WINDOWS || !X86) {
            return new Linker.Option[0];
        }
        try {
            var lookup = MethodHandles.lookup();
            var type = lookup.findClass("jdk.encore.foreign.ExtendedLinkerOptions");
            var factory = lookup.findStatic(type, "stdcall", MethodType.methodType(Linker.Option.class));
            Linker.Option option = (Linker.Option) factory.invokeExact();
            return option == null ? null : new Linker.Option[] { option };
        } catch (Throwable unavailable) {
            if (unavailable instanceof VirtualMachineError fatal)
                throw fatal;
            return null;
        }
    }

    /// Maps compact ABI code characters to FFM layouts.
    public static MemoryLayout layout(char c) {
        return switch (c) {
            case 'p' -> ADDRESS;
            case 'b' -> JAVA_BYTE;
            case 's' -> JAVA_SHORT;
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            case 'f' -> JAVA_FLOAT;
            case 'd' -> JAVA_DOUBLE;
            case 'T' -> CM_TIME_LAYOUT;
            case 'R' -> CM_TIME_RANGE_LAYOUT;
            case 'S' -> CG_SIZE_LAYOUT;
            default -> throw new IllegalArgumentException("Invalid ABI code char: " + c);
        };
    }

    /// Builds a {@link FunctionDescriptor} from a compact ABI code string.
    public static FunctionDescriptor descriptor(String code) {
        MemoryLayout[] args = code.substring(1).chars().mapToObj(c -> layout((char) c)).toArray(MemoryLayout[]::new);
        return code.startsWith("v") ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    private static String cType(char c) {
        return switch (c) {
            case 'v' -> "void";
            case 'p' -> "void*";
            case 'b' -> "char";
            case 's' -> "short";
            case 'i' -> "int";
            case 'l' -> "long long";
            case 'f' -> "float";
            case 'd' -> "double";
            case 'T' -> "struct(long long, int, int, long long)";
            case 'R' -> "struct(struct(long long, int, int, long long), struct(long long, int, int, long long))";
            case 'S' -> "struct(double, double)";
            default -> throw new IllegalArgumentException("Invalid ABI code char: " + c);
        };
    }

    private static String entriesJson(List<String> codes, Map<String, Integer> variadic) {
        return codes.stream().distinct().map(code -> {
            String base = "      {\"returnType\": \"" + cType(code.charAt(0))
                    + "\", \"parameterTypes\": ["
                    + code.substring(1).chars().mapToObj(c -> "\"" + cType((char) c) + "\"")
                            .collect(Collectors.joining(", "))
                    + "]";
            Integer varArg = variadic.get(code);
            return varArg == null ? base + "}" : base + ", \"options\": {\"firstVariadicArg\": " + varArg + "}}";
        }).collect(Collectors.joining(",\n"));
    }

    /// Returns the canonical GraalVM {@code reachability-metadata.json} content for {@code javafx-media}.
    public static String metadata() {
        // Note: firstVariadicArg=2 is only used for vpppp (g_object_set).
        return "{\n  \"reflection\": [\n    {\"type\": \"javafx.scene.media.MediaView\"}\n  ],\n"
                + "  \"foreign\": {\n    \"downcalls\": [\n" + entriesJson(DOWN, VARIADIC_DOWN)
                + "\n    ],\n    \"upcalls\": [\n" + entriesJson(UP, Map.of()) + "\n    ]\n  }\n}\n";
    }

    /// Selects {@code objc_msgSend_stret} on x86_64 when returning aggregates larger than 16 bytes (e.g. {@code CMTime}).
    public static String objcMessenger(String architecture, String code) {
        String arch = architecture == null ? "" : architecture.toLowerCase(Locale.ROOT);
        boolean intel = arch.equals("amd64") || arch.equals("x86_64");
        MemoryLayout ret = descriptor(code).returnLayout().orElse(null);
        return intel && ret instanceof GroupLayout group && group.byteSize() > 16
                ? "objc_msgSend_stret"
                : "objc_msgSend";
    }

    /// Links an unbound downcall handle for a registered ABI signature.
    public static MethodHandle exact(String code, boolean winStdcall) {
        return exact(code, winStdcall, -1);
    }

    private static MethodHandle exact(String code, boolean winStdcall, int firstVariadicArg) {
        if (!DOWN_SET.contains(code)) {
            throw new IllegalArgumentException("Unregistered media downcall ABI: " + code);
        }
        String key = (winStdcall ? "S:" : firstVariadicArg >= 0 ? "V" + firstVariadicArg + ":" : "C:") + code;
        return EXACT_CACHE.computeIfAbsent(key, _ -> {
            FunctionDescriptor fd = descriptor(code);
            if (winStdcall && WINDOWS) {
                if (WIN_OPTIONS == null) {
                    throw new UnsupportedOperationException("32-bit Windows requires Encore stdcall linker support");
                }
                return Linker.nativeLinker().downcallHandle(fd, WIN_OPTIONS);
            }
            if (firstVariadicArg >= 0) {
                return Linker.nativeLinker().downcallHandle(fd, Linker.Option.firstVariadicArg(firstVariadicArg));
            }
            return Linker.nativeLinker().downcallHandle(fd);
        });
    }

    /// Invokes a registered native function pointer with boxed arguments via {@code asSpreader}/{@code invokeExact}.
    public static Object call(String code, MemorySegment fn, Object... args) {
        return callInternal(code, false, -1, fn, args);
    }

    /// Invokes a registered variadic native function pointer (e.g. {@code g_object_set}).
    public static Object callVariadic(String code, int firstVariadicArg, MemorySegment fn, Object... args) {
        Integer registered = VARIADIC_DOWN.get(code);
        if (registered == null || registered != firstVariadicArg) {
            throw new IllegalArgumentException(
                    "Unregistered variadic media downcall ABI: " + code + "@" + firstVariadicArg);
        }
        return callInternal(code, false, firstVariadicArg, fn, args);
    }

    /// Invokes a registered Windows COM / Win32 stdcall function pointer.
    public static Object callStdcall(String code, MemorySegment fn, Object... args) {
        return callInternal(code, true, -1, fn, args);
    }

    private static Object callInternal(String code, boolean winStdcall, int firstVariadicArg, MemorySegment fn,
            Object... args) {
        if (!DOWN_SET.contains(code)) {
            throw new IllegalArgumentException("Unregistered media downcall ABI: " + code);
        }
        String key = (winStdcall ? "S:" : firstVariadicArg >= 0 ? "V" + firstVariadicArg + ":" : "C:") + code;
        MethodHandle spread = SPREAD_CACHE.computeIfAbsent(key, _ -> {
            MethodHandle handle = exact(code, winStdcall, firstVariadicArg);
            int argCount = handle.type().parameterCount() - 1;
            return handle.asSpreader(Object[].class, argCount)
                    .asType(MethodType.methodType(Object.class, MemorySegment.class, Object[].class));
        });
        try {
            return (Object) spread.invokeExact(fn, args);
        } catch (Throwable failure) {
            throw new IllegalStateException("Native media call failed: " + code, failure);
        }
    }

    /// Reads a COM vtable entry function pointer at {@code index}.
    public static MemorySegment comVtable(MemorySegment comObject, int index) {
        MemorySegment vtablePtr = comObject.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
        return vtablePtr.reinterpret((index + 1L) * ADDRESS.byteSize()).get(ADDRESS, index * ADDRESS.byteSize());
    }

    /// Creates an exception-guarded upcall stub for a registered callback signature.
    public static MemorySegment stub(String code, MethodHandles.Lookup lookup, String methodName,
            Arena arena, boolean winStdcall) {
        if (!UP_SET.contains(code)) {
            throw new IllegalArgumentException("Unregistered media upcall ABI: " + code);
        }
        FunctionDescriptor fd = descriptor(code);
        try {
            MethodHandle target = lookup.findStatic(lookup.lookupClass(), methodName, fd.toMethodType());
            Object fallback = switch (code.charAt(0)) {
                case 'i' -> -1;
                case 'l' -> 0L;
                case 'p' -> NULL;
                default -> null;
            };
            MethodHandle catcher = MethodHandles.lookup().findStatic(
                    MediaSystemABI.class, "guardCallback",
                    MethodType.methodType(Object.class, Object.class, Throwable.class))
                    .bindTo(fallback)
                    .asType(MethodType.methodType(target.type().returnType(), Throwable.class));
            MethodHandle guarded = MethodHandles.catchException(target, Throwable.class, catcher);
            if (winStdcall && WINDOWS) {
                if (WIN_OPTIONS == null) {
                    throw new UnsupportedOperationException("32-bit Windows requires Encore stdcall linker support");
                }
                return Linker.nativeLinker().upcallStub(guarded, fd, arena, WIN_OPTIONS);
            }
            return Linker.nativeLinker().upcallStub(guarded, fd, arena);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static Object guardCallback(Object fallback, Throwable failure) {
        System.getLogger("javafx.media").log(System.Logger.Level.WARNING, "Native media callback failed", failure);
        return fallback;
    }

    /// Attempts to load the first available shared library or macOS framework without throwing.
    public static Optional<SymbolLookup> tryLoadLibrary(String... candidates) {
        for (String name : candidates) {
            try {
                return Optional.of(SymbolLookup.libraryLookup(name, Arena.global()));
            } catch (IllegalArgumentException | IllegalCallerException | UnsatisfiedLinkError ignored) {
                if (!name.startsWith("/") && isLinuxOrBSD()) {
                    Path bsd = Path.of("/usr/local/lib", name);
                    if (Files.isRegularFile(bsd)) {
                        try {
                            return Optional.of(SymbolLookup.libraryLookup(bsd, Arena.global()));
                        } catch (IllegalArgumentException | IllegalCallerException | UnsatisfiedLinkError ignored2) {
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /// Attempts to load a macOS system framework.
    public static Optional<SymbolLookup> tryLoadFramework(String name) {
        return tryLoadLibrary("/System/Library/Frameworks/" + name + ".framework/" + name);
    }

    /// Encodes a COM GUID string into a 16-byte global {@link MemorySegment}.
    public static MemorySegment guid(String text) {
        var id = java.util.UUID.fromString(text);
        MemorySegment data = Arena.global().allocate(16, 8);
        long high = id.getMostSignificantBits();
        data.set(JAVA_INT, 0, (int) (high >>> 32));
        data.set(JAVA_SHORT, 4, (short) (high >>> 16));
        data.set(JAVA_SHORT, 6, (short) high);
        data.set(JAVA_LONG, 8, Long.reverseBytes(id.getLeastSignificantBits()));
        return data;
    }

    /// Decodes a borrowed UTF-8 C string pointer safely.
    public static String readUtf8(MemorySegment ptr) {
        return ptr.address() == 0 ? "" : ptr.reinterpret(65536).getString(0);
    }

    /// Allocates a null-terminated UTF-16LE string (Windows {@code LPCWSTR}).
    public static MemorySegment allocateUtf16(Arena arena, String value) {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        MemorySegment seg = arena.allocate(bytes.length + 2L, 2);
        MemorySegment.copy(bytes, 0, seg, JAVA_BYTE, 0, bytes.length);
        seg.set(JAVA_SHORT, bytes.length, (short) 0);
        return seg;
    }

    /// Reads a null-terminated UTF-16LE string pointer (Windows {@code LPWSTR}).
    public static String readUtf16(MemorySegment ptr) {
        if (ptr.address() == 0) {
            return "";
        }
        MemorySegment view = ptr.reinterpret(32768);
        int len = 0;
        while (len + 1 < 32768 && view.get(JAVA_SHORT, len) != 0) {
            len += 2;
        }
        byte[] bytes = new byte[len];
        MemorySegment.copy(view, JAVA_BYTE, 0, bytes, 0, len);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_16LE);
    }

    /// Exposes the registered downcall count for diagnostic tests.
    public static List<String> registeredDowncalls() {
        return Arrays.asList(DOWN.toArray(String[]::new));
    }
}
