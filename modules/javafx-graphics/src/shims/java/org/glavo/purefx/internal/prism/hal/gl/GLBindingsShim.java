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

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import java.lang.foreign.MemorySegment;
import java.util.function.Function;

/// Test shim exposing package-private GLBindings validation without a live GL context.
public final class GLBindingsShim {
    private GLBindingsShim() {}

    public static GLBindings bindUnverified(Function<String, MemorySegment> lookup, boolean gles) {
        var stub = new GLPlatform() {
            @Override
            public MemorySegment procAddress(String name) {
                return lookup.apply(name);
            }

            @Override
            public void makeDeviceContextCurrent() {}

            @Override
            public NativeSurface createSurface(NativeHandleCapability handles, int width, int height) {
                throw new UnsupportedOperationException();
            }

            @Override
            public boolean isGLES() {
                return gles;
            }

            @Override
            public String platformName() {
                return "stub";
            }

            @Override
            public void close() {}
        };
        return new GLBindings(stub, false);
    }

    public static String shaderProfile(String version, boolean gles) {
        return GLProfile.select(version, gles).shader;
    }

    public static boolean hasProgramBinarySymbols(GLBindings bindings) {
        return bindings.hasProgramBinarySymbols();
    }
}
