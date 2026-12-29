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

package org.glavo.purefx.internal.prism.hal.gl;

import org.glavo.purefx.internal.glass.PurePlatformRegistry;
import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// One render-thread context shared by offscreen work and all window drawables.
@NotNullByDefault
interface GLPlatform extends AutoCloseable {
    static GLPlatform open(boolean gles, @Nullable NativeHandleCapability target) {
        String os = System.getProperty("os.name");
        if ("xdg".equals(PurePlatformRegistry.defaultPlatform()))
            return EGLPlatform.open(gles, target);
        if (!gles && os.startsWith("Windows"))
            return WGLPlatform.open();
        if (!gles && os.startsWith("Mac"))
            return new MacOSGLPlatform();
        throw new UnsupportedOperationException("Unsupported GL profile on " + os);
    }

    /// Represents a native window presentation target bound to the owning platform context.
    @NotNullByDefault
    interface NativeSurface extends AutoCloseable {
        /// Makes this window surface current for the device's OpenGL context.
        void makeCurrent();

        /// Resizes the native surface backing store when required by the platform (e.g., Wayland EGL).
        void resize(int width, int height);

        /// Applies the requested vertical-sync interval (cached by the implementation) and swaps buffers.
        void swapBuffers(boolean vsync);

        /// Releases the native surface without destroying the caller-owned window handle.
        @Override
        void close();
    }

    /// Resolves an OpenGL function pointer for the active context, returning `NULL` if unavailable.
    MemorySegment procAddress(String name);

    /// Makes the device's hidden/surfaceless context current.
    void makeDeviceContextCurrent();

    /// Creates a window presentation surface borrowing the platform window handle.
    NativeSurface createSurface(NativeHandleCapability handles, int width, int height);

    /// Selects the shader dialect and GL API.
    boolean isGLES();

    /// Returns the OpenGL shading language version string label for diagnostics/caching.
    String platformName();

    /// Destroys the context and any helper window or display owned by this platform instance.
    @Override
    void close();
}
