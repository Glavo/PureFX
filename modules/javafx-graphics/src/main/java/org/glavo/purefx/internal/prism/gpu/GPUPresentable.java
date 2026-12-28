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

import com.sun.glass.ui.Screen;
import com.sun.javafx.geom.Rectangle;
import com.sun.prism.*;
import com.sun.prism.impl.PrismSettings;
import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.PureGPUSurface;

/// Preserve undamaged pixels across swaps independently of the window system's buffer age.
final class GPUPresentable implements Presentable, GraphicsResource {
    private final PureGPUContext context;
    private final PureGPUResourceFactory factory;
    private final NativeHandleCapability handle;
    private final PureGPUSurface surface;
    private GPURenderTarget target;
    private int width, height;
    private float scaleX, scaleY;
    private Rectangle damage;
    private boolean locked;

    GPUPresentable(PureGPUResourceFactory factory, PureGPUContext context, PresentableState state) {
        this.factory = factory;
        this.context = context;
        handle = state.getNativeSurface();
        width = state.getOutputWidth();
        height = state.getOutputHeight();
        surface = context.device.createSurface(handle, width, height);
        allocate(state);
    }

    private void allocate(PresentableState state) {
        scaleX = state.getRenderScaleX();
        scaleY = state.getRenderScaleY();
        target = (GPURenderTarget) factory.createRTTexture(state.getRenderWidth(), state.getRenderHeight(),
                Texture.WrapMode.CLAMP_NOT_NEEDED, state.isMSAA());
        locked = target != null;
    }

    @Override
    public boolean lockResources(PresentableState state) {
        if (!handle.equals(state.getNativeSurface()) || target == null)
            return true;
        if (width != state.getOutputWidth() || height != state.getOutputHeight()) {
            width = state.getOutputWidth();
            height = state.getOutputHeight();
            surface.resize(width, height);
        }
        if (state.getRenderWidth() != target.getContentWidth() || state.getRenderHeight() != target.getContentHeight()
                || scaleX != state.getRenderScaleX() || scaleY != state.getRenderScaleY()) {
            target.dispose();
            allocate(state);
        } else {
            target.lock();
            locked = true;
        }
        return target == null || target.isSurfaceLost();
    }

    @Override
    public Graphics createGraphics() {
        if (target == null)
            return null;
        var graphics = target.createGraphics();
        graphics.scale(scaleX, scaleY);
        return graphics;
    }

    @Override
    public boolean prepare(Rectangle dirty) {
        try {
            context.flushVertexBuffer();
            damage = dirty == null ? new Rectangle(0, 0, width, height) : new Rectangle(dirty);
            return target != null && !target.isSurfaceLost();
        } finally {
            if (locked) {
                locked = false;
                target.unlock();
            }
        }
    }

    @Override
    public boolean present() {
        surface.present(target.handle(), PrismSettings.isVsyncEnabled, damage.x, damage.y, damage.width, damage.height);
        return true;
    }

    @Override
    public void dispose() {
        if (target != null)
            target.dispose();
        surface.close();
    }

    @Override
    public Screen getAssociatedScreen() {
        return context.getAssociatedScreen();
    }

    @Override
    public int getPhysicalWidth() {
        return width;
    }

    @Override
    public int getPhysicalHeight() {
        return height;
    }

    @Override
    public int getContentX() {
        return 0;
    }

    @Override
    public int getContentY() {
        return 0;
    }

    @Override
    public int getContentWidth() {
        return width;
    }

    @Override
    public int getContentHeight() {
        return height;
    }

    @Override
    public float getPixelScaleFactorX() {
        return scaleX;
    }

    @Override
    public float getPixelScaleFactorY() {
        return scaleY;
    }

    @Override
    public void setOpaque(boolean opaque) {
        target.setOpaque(opaque);
    }

    @Override
    public boolean isOpaque() {
        return target != null && target.isOpaque();
    }

    @Override
    public boolean isMSAA() {
        return target != null && target.isMSAA();
    }
}
