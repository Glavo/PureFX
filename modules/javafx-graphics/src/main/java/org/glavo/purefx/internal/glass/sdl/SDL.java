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

package org.glavo.purefx.internal.glass.sdl;

import org.glavo.purefx.internal.ffi.NativeLibraries;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.List;

import static java.lang.foreign.ValueLayout.*;

/// SDL 3.2 C ABI. Booleans occupy one byte. No callbacks or object addresses escape to SDL.
@SuppressWarnings("restricted")
enum SDL {
    SDL_GetVersion(FunctionDescriptor.of(JAVA_INT)),
    SDL_SetMainReady(FunctionDescriptor.ofVoid()),
    SDL_GetHint(FunctionDescriptor.of(ADDRESS, ADDRESS)),
    SDL_SetHint(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS)),
    SDL_ResetHint(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_InitSubSystem(FunctionDescriptor.of(JAVA_BYTE, JAVA_INT)),
    SDL_QuitSubSystem(FunctionDescriptor.ofVoid(JAVA_INT)),
    SDL_GetError(FunctionDescriptor.of(ADDRESS)),
    SDL_free(FunctionDescriptor.ofVoid(ADDRESS)),
    SDL_RegisterEvents(FunctionDescriptor.of(JAVA_INT, JAVA_INT)),
    SDL_PushEvent(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_WaitEventTimeout(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT)),
    SDL_GetDesktopDisplayMode(FunctionDescriptor.of(ADDRESS, JAVA_INT)),
    SDL_GetDisplays(FunctionDescriptor.of(ADDRESS, ADDRESS)),
    SDL_GetDisplayBounds(FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS)),
    SDL_GetDisplayUsableBounds(FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS)),
    SDL_GetDisplayName(FunctionDescriptor.of(ADDRESS, JAVA_INT)),
    SDL_GetWindowID(FunctionDescriptor.of(JAVA_INT, ADDRESS)),
    SDL_CreateWindow(FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_LONG)),
    SDL_CreatePopupWindow(FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG)),
    SDL_DestroyWindow(FunctionDescriptor.ofVoid(ADDRESS)),
    SDL_GetWindowPixelDensity(FunctionDescriptor.of(JAVA_FLOAT, ADDRESS)),
    SDL_GetWindowPosition(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS)),
    SDL_GetWindowSize(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS)),
    SDL_GetWindowSizeInPixels(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS)),
    SDL_SetWindowSize(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT)),
    SDL_SetWindowPosition(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT)),
    SDL_SetWindowTitle(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS)),
    SDL_SetWindowIcon(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS)),
    SDL_SetWindowParent(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS)),
    SDL_SetWindowMinimumSize(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT)),
    SDL_SetWindowMaximumSize(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT)),
    SDL_SetWindowResizable(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE)),
    SDL_SetWindowAlwaysOnTop(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE)),
    SDL_SetWindowFullscreen(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE)),
    SDL_SetWindowFocusable(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE)),
    SDL_SetWindowOpacity(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_FLOAT)),
    SDL_ShowWindow(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_HideWindow(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_RaiseWindow(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_MinimizeWindow(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_MaximizeWindow(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_RestoreWindow(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_GetWindowSurface(FunctionDescriptor.of(ADDRESS, ADDRESS)),
    SDL_UpdateWindowSurfaceRects(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, JAVA_INT)),
    SDL_LockSurface(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_UnlockSurface(FunctionDescriptor.ofVoid(ADDRESS)),
    SDL_ConvertPixels(FunctionDescriptor.of(
            JAVA_BYTE, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT)),
    SDL_CreateSurfaceFrom(FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT)),
    SDL_DestroySurface(FunctionDescriptor.ofVoid(ADDRESS)),
    SDL_GetModState(FunctionDescriptor.of(JAVA_SHORT)),
    SDL_StartTextInput(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_SetTextInputArea(FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, JAVA_INT)),
    SDL_ClearComposition(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_CreateSystemCursor(FunctionDescriptor.of(ADDRESS, JAVA_INT)),
    SDL_SetCursor(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_DestroyCursor(FunctionDescriptor.ofVoid(ADDRESS)),
    SDL_HideCursor(FunctionDescriptor.of(JAVA_BYTE)),
    SDL_ShowCursor(FunctionDescriptor.of(JAVA_BYTE)),
    SDL_GetMouseFocus(FunctionDescriptor.of(ADDRESS)),
    SDL_GetMouseState(FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS)),
    SDL_GetClipboardText(FunctionDescriptor.of(ADDRESS)),
    SDL_SetClipboardText(FunctionDescriptor.of(JAVA_BYTE, ADDRESS)),
    SDL_HasClipboardText(FunctionDescriptor.of(JAVA_BYTE)),
    SDL_OpenURL(FunctionDescriptor.of(JAVA_BYTE, ADDRESS));

    private static final class Library {
        static final SymbolLookup SYMBOLS = NativeLibraries.load(Arena.global(), names());

        private static List<String> names() {
            String os = System.getProperty("os.name");
            if (os.startsWith("Windows")) {
                return List.of("SDL3.dll");
            }
            if (os.startsWith("Mac")) {
                return List.of("libSDL3.0.dylib", "libSDL3.dylib", "/Library/Frameworks/SDL3.framework/SDL3");
            }
            return List.of("libSDL3.so.0", "libSDL3.so");
        }
    }

    private final FunctionDescriptor descriptor;
    private volatile MethodHandle handle;

    SDL(FunctionDescriptor descriptor) {
        this.descriptor = descriptor;
    }

    private MethodHandle link() {
        var symbol = Library.SYMBOLS.find(name()).orElseThrow(() -> new UnsatisfiedLinkError(name()));
        return Linker.nativeLinker().downcallHandle(symbol, descriptor)
                .asSpreader(Object[].class, descriptor.argumentLayouts().size())
                .asType(MethodType.methodType(Object.class, Object[].class));
    }

    Object call(Object... args) {
        MethodHandle current = handle;
        if (current == null) {
            handle = current = link();
        }
        try {
            return (Object) current.invokeExact(args);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(name(), failure);
        }
    }

    int number(Object... args) {
        return ((Number) call(args)).intValue();
    }

    boolean ok(Object... args) {
        return number(args) != 0;
    }

    void check(Object... args) {
        if (!ok(args)) {
            throw error();
        }
    }

    MemorySegment pointer(Object... args) {
        return (MemorySegment) call(args);
    }

    MemorySegment require(Object... args) {
        MemorySegment pointer = pointer(args);
        if (pointer.address() == 0) {
            throw error();
        }
        return pointer;
    }

    IllegalStateException error() {
        return new IllegalStateException(name() + ": " + string(SDL_GetError.pointer()));
    }

    static String string(MemorySegment pointer) {
        return pointer.address() == 0 ? "" : pointer.reinterpret(Long.MAX_VALUE).getString(0);
    }

    static byte flag(boolean value) {
        return (byte) (value ? 1 : 0);
    }
}
