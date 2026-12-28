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

package org.glavo.purefx.internal.glass.win32.internal;

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// COM slots for IFileDialog, IFileOpenDialog, IShellItem and IShellItemArray.
@NotNullByDefault
enum DialogMethod {
    RELEASE(2),
    SHOW(3, ADDRESS),
    SET_TYPES(4, JAVA_INT, ADDRESS),
    SET_OPTIONS(9, JAVA_INT),
    GET_OPTIONS(10, ADDRESS),
    SET_FOLDER(12, ADDRESS),
    SET_NAME(15, ADDRESS),
    SET_TITLE(17, ADDRESS),
    GET_RESULT(20, ADDRESS),
    SET_EXTENSION(22, ADDRESS),
    GET_RESULTS(27, ADDRESS),
    GET_COUNT(7, ADDRESS),
    GET_ITEM(8, JAVA_INT, ADDRESS),
    DISPLAY_NAME(5, JAVA_INT, ADDRESS);

    /// Vtable index including IUnknown.
    private final int slot;

    /// Foreign signature used by native-image and the linker.
    final FunctionDescriptor signature;

    /// Prepends the interface pointer to the method parameters.
    DialogMethod(int slot, MemoryLayout... parameters) {
        this.slot = slot;
        var args = new MemoryLayout[parameters.length + 1];
        args[0] = ADDRESS;
        System.arraycopy(parameters, 0, args, 1, parameters.length);
        signature = FunctionDescriptor.of(JAVA_INT, args);
    }

    /// Resolves the requested dialog slot.
    @SuppressWarnings("restricted")
    private static MemorySegment entry(MemorySegment self, int slot) {
        var table = self.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0);
        return table.reinterpret(ADDRESS.byteSize() * (slot + 1)).getAtIndex(ADDRESS, slot);
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7))
            check(result);
        return result;
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self, int a0) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7))
            check(result);
        return result;
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self, MemorySegment a0) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7))
            check(result);
        return result;
    }

    /// Invokes a prelinked vtable entry with an exact ABI.
    int call(MemorySegment self, int a0, MemorySegment a1) throws Throwable {
        int result = (int) Native.METHODS[ordinal()].invokeExact(entry(self, slot), self, a0, a1);
        if (this != RELEASE && !(this == SHOW && result == 0x800704C7))
            check(result);
        return result;
    }

    /// Rejects failed COM operations before consuming any out parameters.
    static void check(int hr) {
        if (hr < 0)
            throw new IllegalStateException("Shell HRESULT 0x" + Integer.toHexString(hr));
    }

    /// Delays linkage until the first COM call.
    @org.jetbrains.annotations.NotNullByDefault
    private static final class Native {
        /// Unbound vtable methods with explicit receiver.
        static final java.lang.invoke.MethodHandle[] METHODS = java.util.Arrays.stream(values())
                .map(method -> Linker.nativeLinker().downcallHandle(method.signature, WindowsABI.options()))
                .toArray(java.lang.invoke.MethodHandle[]::new);
    }
}
