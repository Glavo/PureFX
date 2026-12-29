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

package org.glavo.purefx.internal.prism.hal.d3d11;

import org.glavo.purefx.internal.prism.hal.HALDevice;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/// Test shim exposing package-private D3D11 lazy-holder and prewarm state.
public final class D3D11Shim {
    private D3D11Shim() {}

    public static boolean isD3D11Loaded() {
        return Call.isD3D11Loaded();
    }

    public static boolean isCompileResolved() {
        return Call.isCompileResolved();
    }

    public static boolean isResizeBuffersResolved() {
        return Call.isResizeBuffersResolved();
    }

    public static boolean isComIntPPPPResolved() {
        return Call.isComIntPPPPResolved();
    }

    public static boolean isCompilerLoaded() {
        return Call.isCompilerLoaded();
    }

    public static @Nullable String preferredCompilerName() {
        return Call.preferredCompilerName();
    }

    public static boolean compilerAvailable() {
        return Call.compilerAvailable();
    }

    public static byte[] shader(String name, boolean vertex) {
        return DXBC.shader(name, vertex);
    }

    public static @Nullable Path shaderCacheFile(String name, boolean vertex, @Nullable String optLevel) {
        String compiler = Call.preferredCompilerName();
        if (compiler == null)
            return null;
        String source = PureShaderCatalog.get(name).source("hlsl5");
        String entry = vertex ? "vertexMain" : "fragmentMain";
        String profile = vertex ? "vs_5_0" : "ps_5_0";
        return DXBC.cacheFile(name, compiler, entry, profile, DXBC.optimizationFlags(optLevel), source);
    }

    public static int optimizationFlags(@Nullable String level) {
        return DXBC.optimizationFlags(level);
    }

    public static boolean hasPrewarmedSolidColor(HALDevice device) {
        return ((D3D11Device) device).hasPrewarmedSolidColor();
    }

    public static long stagingCapacity(HALDevice device) {
        return ((D3D11Device) device).stagingCapacity();
    }
}
