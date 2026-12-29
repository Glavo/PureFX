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

import java.nio.ByteBuffer;
import org.glavo.purefx.internal.prism.hal.HALPipelineState.Blend;
import org.glavo.purefx.internal.prism.hal.HALPipelineState.Cull;

/// Pixel coordinates start at the top left. Offscreen row zero corresponds to NDC y = -1.
public interface HALCommandEncoder {
    void beginRenderPass(HALTexture target, boolean depth);

    void endRenderPass();

    void viewport(int x, int y, int width, int height);

    void scissor(int x, int y, int width, int height);

    void disableScissor();

    void clear(float red, float green, float blue, float alpha, boolean depth);

    void bindPipeline(HALPipelineState pipeline, Blend blend, boolean depthTest, Cull cull, boolean wireframe);

    void bindTexture(int unit, HALTexture texture, boolean linear, boolean repeat);

    void bindUniform(int slot, HALBuffer buffer);

    /// Index offsets are bytes. Use unsigned 16-bit or 32-bit indices.
    void drawIndexed(HALBuffer vertices, HALBuffer indices, int offset, int count, boolean index32);

    /// Draws indexed primitives starting at a vertex buffer byte offset.
    default void drawIndexed(HALBuffer vertices, int vertexOffset, HALBuffer indices,
            int offset, int count, boolean index32) {
        if (vertexOffset != 0)
            throw new UnsupportedOperationException("Non-zero vertex buffer offset unsupported");
        drawIndexed(vertices, indices, offset, count, index32);
    }

    /// Both rectangles are expressed as endpoint pairs.
    void blit(HALTexture source, HALTexture destination, int sx0, int sy0, int sx1, int sy1,
            int dx0, int dy0, int dx1, int dy1);

    /// Writes BGRA rows at the current position without advancing it.
    void readback(HALTexture source, int x, int y, int width, int height, ByteBuffer data, int stride);

    void sync();
}
