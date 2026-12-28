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

package org.glavo.purefx.internal.ffi.win32;

import java.lang.foreign.Linker;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Selects the Windows system calling convention for both downcalls and callbacks.
@NotNullByDefault
public final class WindowsABI {
    /// Only x86 needs an explicit callee-cleanup option.
    private static final boolean X86 = ValueLayout.ADDRESS.byteSize() == 4;

    /// Missing support must never silently select the x86 C calling convention.
    private static final Linker.Option @Nullable @Unmodifiable [] OPTIONS = resolve();

    /// No instances.
    private WindowsABI() {}

    /// Resolves the optional Encore extension once, without a build-time dependency.
    private static Linker.Option @Nullable @Unmodifiable [] resolve() {
        if (!X86)
            return new Linker.Option[0];
        try {
            var lookup = MethodHandles.lookup();
            var type = lookup.findClass("jdk.encore.foreign.ExtendedLinkerOptions");
            var factory = lookup.findStatic(type, "stdcall", MethodType.methodType(Linker.Option.class));
            @Nullable
            var option = (Linker.Option) factory.invokeExact();
            return option == null ? null : new Linker.Option[] { option };
        } catch (Throwable unavailable) {
            if (unavailable instanceof VirtualMachineError fatal)
                throw fatal;
            return null;
        }
    }

    /// Whether Win32 entry points can be linked with the correct stack discipline.
    public static boolean isSupported() {
        return OPTIONS != null;
    }

    /// Rejects incompatible runtimes before creating native resources.
    public static void requireSupported() {
        if (OPTIONS == null)
            throw new UnsupportedOperationException("32-bit Windows requires stdcall linker support");
    }

    /// Supplies linker options for a Windows API call or callback.
    public static Linker.Option @Unmodifiable [] options() {
        requireSupported();
        return OPTIONS.clone();
    }
}
