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
import com.sun.prism.*;
import com.sun.prism.Texture.Usage;
import com.sun.prism.Texture.WrapMode;
import com.sun.prism.impl.PrismSettings;
import com.sun.prism.impl.TextureResourcePool;
import com.sun.prism.impl.ps.BaseShaderFactory;
import com.sun.prism.ps.Shader;
import org.glavo.purefx.internal.prism.hal.PureGpuDevice;
import org.glavo.purefx.internal.prism.hal.PureGpuTexture;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;

import java.io.InputStream;
import java.util.Map;

public final class PureGpuResourceFactory extends BaseShaderFactory {
    private final GpuTexturePool pool = new GpuTexturePool();
    private final PureGpuDevice device;
    private final PureGpuContext context;

    PureGpuResourceFactory(Screen screen, PureGpuDevice device) {
        this.device = device;
        context = new PureGpuContext(screen, this, device);
    }

    @Override public TextureResourcePool<?> getTextureResourcePool() { return pool; }
    @Override public int getRTTWidth(int width, WrapMode wrap) { return width; }
    @Override public int getRTTHeight(int height, WrapMode wrap) { return height; }
    @Override public boolean isCompatibleTexture(Texture texture) {
        return texture instanceof GpuTexture t && t.context == context;
    }
    @Override public int getMaximumTextureSize() {
        return Math.min(device.info().maxTextureSize(), PrismSettings.maxTextureSize);
    }
    @Override public boolean isFormatSupported(PixelFormat format) {
        return format != PixelFormat.MULTI_YCbCr_420 && format != PixelFormat.BYTE_APPLE_422;
    }

    @Override public Texture createTexture(PixelFormat format, Usage usage, WrapMode wrap, int w, int h) {
        return createTexture(format, usage, wrap, w, h, false);
    }

    @Override public Texture createTexture(PixelFormat format, Usage usage, WrapMode wrap, int w, int h, boolean mipmap) {
        return allocate(format, wrap, w, h, mipmap, false, 1);
    }

    @Override public Texture createTexture(MediaFrame frame) {
        return createTexture(PixelFormat.INT_ARGB_PRE, Usage.DYNAMIC, WrapMode.CLAMP_TO_EDGE,
                frame.getWidth(), frame.getHeight());
    }

    @Override public RTTexture createRTTexture(int width, int height, WrapMode wrap) {
        return createRTTexture(width, height, wrap, false);
    }

    @Override public RTTexture createRTTexture(int width, int height, WrapMode wrap, boolean msaa) {
        int samples = msaa ? Math.clamp(device.info().maxSamples(), 1, 4) : 1;
        return (RTTexture) allocate(PixelFormat.BYTE_BGRA_PRE, wrap, width, height, false, true, samples);
    }

    private GpuTexture allocate(PixelFormat format, WrapMode wrap, int w, int h, boolean mipmap,
                                boolean target, int samples) {
        int border = wrap == WrapMode.CLAMP_TO_ZERO ? 1 : 0;
        int limit = getMaximumTextureSize() - border * 2;
        if (checkDisposed() || !isFormatSupported(format) || w <= 0 || h <= 0 || w > limit || h > limit) return null;
        int pw = w + border * 2, ph = h + border * 2;
        long bytes = target ? pool.estimateRTTextureSize(pw, ph, true) * samples
                + (samples > 1 ? 4L * pw * ph : 0) : pool.estimateTextureSize(pw, ph, format);
        if (!pool.prepareForAllocation(bytes)) return null;
        var type = switch (format) {
            case FLOAT_XYZW -> PureGpuTexture.Format.RGBA32F;
            case BYTE_ALPHA -> PureGpuTexture.Format.R8;
            default -> PureGpuTexture.Format.BGRA8;
        };
        var storage = new GpuTexture.Storage(context, pool, device.createTexture(type, pw, ph, target, samples), bytes);
        return target ? new GpuRenderTarget(context, storage, wrap, border, w, h)
                : new GpuTexture(context, storage, format, wrap, border, w, h, mipmap);
    }

    @Override public Presentable createPresentable(PresentableState state) {
        if (checkDisposed() || state.getNativeSurface() == null) return null;
        return new GpuPresentable(this, context, state);
    }

    @Override public Shader createStockShader(String name) {
        if (name.startsWith("LinearConvolve")) {
            int separator = name.lastIndexOf('_');
            if (separator > 0) name = name.substring(0, separator);
        }
        return new GpuShader(context, PureShaderCatalog.get(name));
    }

    @Override public Shader createShader(String name, Map<String, Integer> samplers, Map<String, Integer> params,
                                         int maxCoord, boolean pixcoord, boolean color) {
        return createStockShader(name);
    }

    @Override public Shader createShader(String name, InputStream input, Map<String, Integer> samplers,
                                         Map<String, Integer> params, int maxCoord, boolean pixcoord, boolean color) {
        return createStockShader(name);
    }

    @Override public PhongMaterial createPhongMaterial() { return new GpuPhongMaterial(this); }
    @Override public MeshView createMeshView(Mesh mesh) { return new GpuMeshView(context, (GpuMesh) mesh); }
    @Override public Mesh createMesh() { return new GpuMesh(device); }

    @Override public void dispose() {
        if (isDisposed()) return;
        context.dispose();
        super.dispose();
    }
}
