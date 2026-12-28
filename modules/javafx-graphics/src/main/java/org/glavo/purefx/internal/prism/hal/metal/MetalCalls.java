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

package org.glavo.purefx.internal.prism.hal.metal;

import org.glavo.purefx.internal.glass.macos.internal.MacOSObjC;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.MemoryLayout.structLayout;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// Metal's additional by-value arguments to objc_msgSend. All return values are scalar.
public final class MetalCalls {
    private static final StructLayout SIZE = structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG);
    private static final StructLayout SCISSOR = structLayout(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG);
    private static final StructLayout VIEWPORT = structLayout(JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE,
            JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);
    private static final StructLayout CLEAR = structLayout(JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE, JAVA_DOUBLE);

    enum Operation {
        DEVICE(FunctionDescriptor.of(ADDRESS)),
        ALLOCATE(FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS, JAVA_LONG, JAVA_LONG)),
        BIND_BUFFER(message(ADDRESS, JAVA_LONG, JAVA_LONG)),
        VIEW(message(VIEWPORT)),
        CLIP(message(SCISSOR)),
        COLOR(message(CLEAR)),
        DRAW(message(JAVA_LONG, JAVA_LONG, JAVA_LONG, ADDRESS, JAVA_LONG)),
        TRIANGLE(message(JAVA_LONG, JAVA_LONG, JAVA_LONG)),
        UPLOAD(message(ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG, SIZE, ADDRESS, JAVA_LONG, JAVA_LONG, SIZE)),
        DOWNLOAD(message(ADDRESS, JAVA_LONG, JAVA_LONG, SIZE, SIZE, ADDRESS, JAVA_LONG, JAVA_LONG, JAVA_LONG));

        final FunctionDescriptor descriptor;

        Operation(FunctionDescriptor descriptor) {
            this.descriptor = descriptor;
        }

        private static FunctionDescriptor message(MemoryLayout... parameters) {
            return FunctionDescriptor.ofVoid(ADDRESS, ADDRESS).appendArgumentLayouts(parameters);
        }
    }

    private MetalCalls() {}

    /// Enumerates the ABI without loading Apple frameworks on the build host.
    public static List<FunctionDescriptor> downcalls() {
        return java.util.Arrays.stream(Operation.values()).map(op -> op.descriptor).toList();
    }

    private static final class Native {
        static final Map<Operation, MethodHandle> CALLS = link();

        private static Map<Operation, MethodHandle> link() {
            var symbols = SymbolLookup.libraryLookup("/System/Library/Frameworks/Metal.framework/Metal",
                    Arena.global());
            var functions = new LinkedHashMap<Operation, MethodHandle>();
            for (var op : Operation.values()) {
                var address = op == Operation.DEVICE ? symbols.find("MTLCreateSystemDefaultDevice").orElseThrow()
                        : MacOSObjC.symbol("objc_msgSend");
                var handle = Linker.nativeLinker().downcallHandle(address, op.descriptor);
                functions.put(op, handle.asSpreader(Object[].class, handle.type().parameterCount())
                        .asType(MethodType.methodType(Object.class, Object[].class)));
            }
            return Map.copyOf(functions);
        }
    }

    private static Object invoke(Operation op, Object... args) {
        try {
            return (Object) Native.CALLS.get(op).invokeExact(args);
        } catch (Throwable failure) {
            throw new IllegalStateException("Metal call failed: " + op, failure);
        }
    }

    static void command(Operation op, MemorySegment receiver, String selector, Object... args) {
        var values = new Object[args.length + 2];
        values[0] = receiver;
        values[1] = sel(selector);
        System.arraycopy(args, 0, values, 2, args.length);
        invoke(op, values);
    }

    static MemorySegment defaultDevice() {
        return (MemorySegment) invoke(Operation.DEVICE);
    }

    static MemorySegment buffer(MemorySegment device, long length) {
        return require((MemorySegment) invoke(Operation.ALLOCATE, device, sel("newBufferWithLength:options:"),
                length, 0L), "shared buffer");
    }

    static void property(MemorySegment receiver, String selector, long value) {
        msg("vl", receiver, selector, value);
    }

    static MemorySegment at(MemorySegment array, long index) {
        return (MemorySegment) msg("pl", array, "objectAtIndexedSubscript:", index);
    }

    static MemorySegment descriptor(String type) {
        return require(ptr(cls(type), "new"), type);
    }

    static MemorySegment require(MemorySegment value, String label) {
        if (value.address() == 0)
            throw new IllegalStateException("Cannot create Metal " + label);
        return value;
    }

    static MemorySegment checked(MemorySegment result, MemorySegment error, String label) {
        if (result.address() != 0)
            return result;
        var cause = error.get(ADDRESS, 0);
        throw new IllegalStateException("Cannot compile " + label + ": " + text(ptr(cause, "localizedDescription")));
    }

    static void release(MemorySegment value) {
        if (value != null && value.address() != 0)
            send(value, "release");
    }
}
