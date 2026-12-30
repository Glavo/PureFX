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

package org.glavo.purefx.internal.prism.hal;

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;

import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;

import java.util.List;

/// Render-thread device. Closing it releases all remaining resources.
public interface HALDevice extends AutoCloseable {
    GPUAdapterInfo info();

    /// Changes when previously rendered pixels can no longer be assumed intact.
    default long cacheGeneration() { return 0; }

    /// Whether dynamic vertex uploads support non-zero offsets without discarding earlier slices.
    default boolean supportsStreamingVertexOffset() { return false; }

    HALTexture createTexture(HALTexture.Format format, int width, int height, boolean renderTarget,
            int samples);

    HALSurface createSurface(NativeHandleCapability handle, int width, int height);

    HALBuffer createBuffer(HALBuffer.Kind kind, int capacity);

    default String shaderProfile() {
        return info().gles() ? "essl300" : "glsl330";
    }

    default boolean supportsGradientShaders() { return true; }

    default boolean supportsShaderEffects() { return true; }

    default boolean supports3D() { return info().supports3D(); }

    default int maskBytesPerPixel() { return 1; }

    default boolean supportsFloatTextures() { return true; }

    default HALPipelineState createPipeline(String vertexName, String fragmentName,
            HALPipelineState.Layout layout) {
        var vertex = PureShaderCatalog.get(vertexName);
        var fragment = PureShaderCatalog.get(fragmentName);
        var profile = shaderProfile();
        return createPipeline(vertex.source(profile), fragment.source(profile), layout, fragment.samplers());
    }

    default HALPipelineState createPipeline(String vertexSource, String fragmentSource,
            HALPipelineState.Layout layout, List<String> samplers) {
        throw new UnsupportedOperationException("This device requires catalog shaders");
    }

    HALCommandEncoder encoder();

    /// Borrows a shared BGRA image until the returned texture is closed.
    default HALTexture importDXGI(long handle, int width, int height) {
        throw new UnsupportedOperationException("DXGI sharing unavailable");
    }

    @Override
    void close();
}
