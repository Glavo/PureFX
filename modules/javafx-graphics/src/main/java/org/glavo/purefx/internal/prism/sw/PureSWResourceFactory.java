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

package org.glavo.purefx.internal.prism.sw;

import com.sun.glass.ui.Screen;
import com.sun.prism.*;
import com.sun.prism.Texture.Usage;
import com.sun.prism.Texture.WrapMode;
import com.sun.prism.impl.BaseResourceFactory;
import com.sun.prism.impl.TextureResourcePool;
import com.sun.prism.impl.shape.BasicRoundRectRep;
import com.sun.prism.impl.shape.BasicShapeRep;
import com.sun.prism.shape.ShapeRep;

public final class PureSWResourceFactory extends BaseResourceFactory {
    private static final ShapeRep SHAPE = new BasicShapeRep();
    private static final ShapeRep RECT = new BasicRoundRectRep();
    private static final int LIMIT = 32768;
    private final Screen screen;
    final PureSWContext context = new PureSWContext();
    final PureSWTexturePool pool = new PureSWTexturePool();

    public PureSWResourceFactory(Screen screen) {
        this.screen = screen;
    }

    public Screen getScreen() {
        return screen;
    }

    @Override
    public TextureResourcePool<?> getTextureResourcePool() {
        return pool;
    }

    @Override
    public ShapeRep createArcRep() {
        return SHAPE;
    }

    @Override
    public ShapeRep createEllipseRep() {
        return SHAPE;
    }

    @Override
    public ShapeRep createRoundRectRep() {
        return RECT;
    }

    @Override
    public ShapeRep createPathRep() {
        return SHAPE;
    }

    @Override
    public int getRTTWidth(int width, WrapMode wrap) {
        return width;
    }

    @Override
    public int getRTTHeight(int height, WrapMode wrap) {
        return height;
    }

    @Override
    public boolean isCompatibleTexture(Texture texture) {
        return texture instanceof PureSWTexture t && t.factory == this;
    }

    @Override
    public int getMaximumTextureSize() {
        return LIMIT;
    }

    @Override
    protected boolean canClampToZero() {
        return true;
    }

    @Override
    public boolean isFormatSupported(PixelFormat format) {
        return switch (format) {
            case INT_ARGB_PRE, BYTE_BGRA_PRE, BYTE_RGB, BYTE_GRAY, BYTE_ALPHA -> true;
            default -> false;
        };
    }

    private boolean reserve(int w, int h, PixelFormat format) {
        if (isDisposed() || w <= 0 || h <= 0 || w > LIMIT || h > LIMIT)
            return false;
        return pool.prepareForAllocation(pool.estimateTextureSize(w, h, format));
    }

    @Override
    public Presentable createPresentable(PresentableState state) {
        return reserve(state.getRenderWidth(), state.getRenderHeight(), PixelFormat.INT_ARGB_PRE)
                ? new PureSWPresentable(state, this)
                : null;
    }

    @Override
    public PureSWRTTexture createRTTexture(int w, int h, WrapMode wrap, boolean msaa) {
        return createRTTexture(w, h, wrap);
    }

    @Override
    public PureSWRTTexture createRTTexture(int w, int h, WrapMode wrap) {
        return reserve(w, h, PixelFormat.INT_ARGB_PRE) ? new PureSWRTTexture(this, wrap, w, h) : null;
    }

    @Override
    public Texture createTexture(PixelFormat format, Usage usage, WrapMode wrap, int w, int h) {
        if (!isFormatSupported(format) || !reserve(w, h, format))
            return null;
        return format == PixelFormat.BYTE_ALPHA ? new PureSWMaskTexture(this, wrap, w, h)
                : new PureSWARGBPreTexture(this, format, wrap, w, h);
    }

    @Override
    public Texture createTexture(PixelFormat format, Usage usage, WrapMode wrap, int w, int h, boolean mipmap) {
        return createTexture(format, usage, wrap, w, h);
    }

    @Override
    public Texture createTexture(MediaFrame frame) {
        return createTexture(PixelFormat.INT_ARGB_PRE, Usage.DYNAMIC, WrapMode.CLAMP_TO_EDGE, frame.getWidth(),
                frame.getHeight());
    }

    @Override
    public PhongMaterial createPhongMaterial() {
        return new PureSWPhongMaterial(this);
    }

    @Override
    public MeshView createMeshView(Mesh mesh) {
        return new PureSWMeshView((PureSWMesh) mesh);
    }

    @Override
    public Mesh createMesh() {
        return new PureSWMesh(this);
    }

    @Override
    public void trimScratchMemory() {
        context.trimScratchMemory();
    }

    @Override
    public void dispose() {
        trimScratchMemory();
        super.dispose();
    }
}
