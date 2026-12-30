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

package org.glavo.purefx.internal.prism.gpu;

import com.sun.prism.CompositeMode;
import com.sun.prism.RenderTarget;
import com.sun.prism.impl.ps.BaseShaderGraphics;
import com.sun.prism.paint.Color;

final class GPUGraphics extends BaseShaderGraphics {
    private final GPUContext context;

    GPUGraphics(GPUContext context, RenderTarget target) {
        super(context, target);
        this.context = context;
    }

    @Override
    protected boolean supportsGradientShaders() {
        return context.device.supportsGradientShaders();
    }

    @Override
    public void clear(Color color) {
        context.validateClearOp(this);
        context.clear(color, isDepthBuffer());
        getRenderTarget().setOpaque(color.isOpaque());
    }

    @Override
    public void fillRect(float x, float y, float width, float height) {
        if (getCompositeMode() != CompositeMode.CLEAR) {
            super.fillRect(x, y, width, height);
            return;
        }
        // Apply coverage to the destination, including the antialias fringe of Canvas.clearRect.
        var paint = getPaint();
        float alpha = getExtraAlpha();
        try {
            setCompositeMode(CompositeMode.DST_OUT);
            setPaint(Color.WHITE);
            setExtraAlpha(1);
            super.fillRect(x, y, width, height);
        } finally {
            setExtraAlpha(alpha);
            setPaint(paint);
            setCompositeMode(CompositeMode.CLEAR);
        }
    }

    @Override
    public void sync() {
        context.flushVertexBuffer();
        context.encoder.sync();
    }
}
