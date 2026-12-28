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
import org.glavo.purefx.internal.prism.hal.PureGPUPipelineState.Blend;
import org.glavo.purefx.internal.prism.hal.PureGPUPipelineState.Cull;

/// Pixel coordinates start at the top left. Offscreen row zero corresponds to NDC y = -1.
public interface PureGPUCommandEncoder {
    void beginRenderPass(PureGPUTexture target, boolean depth);

    void endRenderPass();

    void viewport(int x, int y, int width, int height);

    void scissor(int x, int y, int width, int height);

    void disableScissor();

    void clear(float red, float green, float blue, float alpha, boolean depth);

    void bindPipeline(PureGPUPipelineState pipeline, Blend blend, boolean depthTest, Cull cull, boolean wireframe);

    void bindTexture(int unit, PureGPUTexture texture, boolean linear, boolean repeat);

    void bindUniform(int slot, PureGPUBuffer buffer);

    /// Index offsets are bytes. Use unsigned 16-bit or 32-bit indices.
    void drawIndexed(PureGPUBuffer vertices, PureGPUBuffer indices, int offset, int count, boolean index32);

    /// Both rectangles are expressed as endpoint pairs.
    void blit(PureGPUTexture source, PureGPUTexture destination, int sx0, int sy0, int sx1, int sy1,
            int dx0, int dy0, int dx1, int dy1);

    /// Writes BGRA rows at the current position without advancing it.
    void readback(PureGPUTexture source, int x, int y, int width, int height, ByteBuffer data, int stride);

    void sync();
}
