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

package org.glavo.purefx.internal.prism.sw.effect;

import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.scenario.effect.Blend;
import com.sun.scenario.effect.Effect;
import com.sun.scenario.effect.FilterContext;
import com.sun.scenario.effect.ImageData;
import com.sun.scenario.effect.InvertMask;
import com.sun.scenario.effect.impl.EffectPeer;
import com.sun.scenario.effect.impl.HeapImage;
import com.sun.scenario.effect.impl.Renderer;
import com.sun.scenario.effect.impl.state.RenderState;
import com.sun.scenario.effect.impl.sw.java.JSWEffectPeer;
import org.glavo.purefx.internal.prism.sw.PureRasterWorkers;

/** Integer-aligned mask, source-atop and source-over passes for inner and drop shadows. */
public final class ShadowCompositePeer extends JSWEffectPeer<RenderState> implements PureRasterWorkers.Task {
    private static final int TILE = 32;

    private static final class Input {
        int[] pixels;
        int stride;
        int minX;
        int minY;
        int width;
        int height;

        void set(ImageData data, Rectangle output) {
            HeapImage image = (HeapImage) data.getUntransformedImage();
            Rectangle bounds = data.getUntransformedBounds();
            pixels = image.getPixelArray();
            stride = image.getScanlineStride();
            minX = bounds.x + (int) data.getTransform().getMxt() - output.x;
            minY = bounds.y + (int) data.getTransform().getMyt() - output.y;
            width = bounds.width;
            height = bounds.height;
        }

        int sample(int x, int y) {
            x -= minX;
            y -= minY;
            return x < 0 || y < 0 || x >= width || y >= height ? 0 : pixels[y * stride + x];
        }
    }

    private final EffectPeer<RenderState> fallback;
    private final Input bottom = new Input();
    private final Input top = new Input();
    private int[] output;
    private int stride;
    private int width;
    private int height;
    private int columns;
    private boolean invert;
    private boolean atop;

    public ShadowCompositePeer(FilterContext context, Renderer renderer, String name,
            EffectPeer<RenderState> fallback) {
        super(context, renderer, name);
        this.fallback = fallback;
    }

    @Override
    public ImageData filter(Effect effect, RenderState state, BaseTransform transform,
            Rectangle clip, ImageData... inputs) {
        for (ImageData input : inputs) {
            BaseTransform tx = input.getTransform();
            if (!tx.isTranslateOrIdentity() || tx.getMxt() != (int) tx.getMxt() || tx.getMyt() != (int) tx.getMyt()) {
                return fallback.filter(effect, state, transform, clip, inputs);
            }
        }
        if (effect instanceof Blend blend && blend.getOpacity() != 1) {
            return fallback.filter(effect, state, transform, clip, inputs);
        }

        Rectangle bounds = effect.getResultBounds(transform, clip, inputs);
        width = bounds.width;
        height = bounds.height;
        HeapImage result = (HeapImage) getRenderer().getCompatibleImage(width, height);
        if (result == null) {
            return new ImageData(getFilterContext(), null, bounds);
        }
        try {
            output = result.getPixelArray();
            stride = result.getScanlineStride();
            bottom.set(inputs[0], bounds);
            invert = effect instanceof InvertMask;
            atop = effect instanceof Blend;
            if (effect instanceof InvertMask mask) {
                bottom.minX += mask.getOffsetX();
                bottom.minY += mask.getOffsetY();
            } else {
                top.set(inputs[1], bounds);
            }
            columns = Math.ceilDiv(width, TILE);
            int count = columns * Math.ceilDiv(height, TILE);
            if (count >= 64) {
                PureRasterWorkers.run(count, this);
            } else {
                for (int i = 0; i < count; i++) {
                    run(i);
                }
            }
        } finally {
            bottom.pixels = top.pixels = output = null;
        }
        return new ImageData(getFilterContext(), result, bounds);
    }

    @Override
    public void run(int index) {
        int x0 = index % columns * TILE;
        int y0 = index / columns * TILE;
        int x1 = Math.min(width, x0 + TILE);
        int y1 = Math.min(height, y0 + TILE);
        if (invert) {
            for (int y = y0; y < y1; y++) {
                int offset = y * stride;
                for (int x = x0; x < x1; x++) {
                    int base = bottom.sample(x, y);
                    output[offset + x] = (255 - (base >>> 24)) * 0x01010101;
                }
            }
        } else if (atop) {
            for (int y = y0; y < y1; y++) {
                int offset = y * stride;
                for (int x = x0; x < x1; x++) {
                    int base = bottom.sample(x, y);
                    int overlay = top.sample(x, y);
                    output[offset + x] = overlay == 0 || base == 0 ? base : composeAtop(base, overlay);
                }
            }
        } else {
            for (int y = y0; y < y1; y++) {
                int offset = y * stride;
                for (int x = x0; x < x1; x++) {
                    int base = bottom.sample(x, y);
                    int overlay = top.sample(x, y);
                    output[offset + x] = overlay == 0 ? base : composeOver(base, overlay);
                }
            }
        }
    }

    // Exact equivalent of (value + 127) / 255 for all value in [0, 65025].
    private static int div255Round(int value) {
        int t = value + 128;
        return (t + (t >>> 8)) >>> 8;
    }

    private static int composeAtop(int base, int overlay) {
        int inverse = 255 - (overlay >>> 24);
        int coverage = base >>> 24;
        int r = div255Round(((overlay >>> 16) & 255) * coverage + ((base >>> 16) & 255) * inverse);
        int g = div255Round(((overlay >>> 8) & 255) * coverage + ((base >>> 8) & 255) * inverse);
        int b = div255Round((overlay & 255) * coverage + (base & 255) * inverse);
        return (coverage << 24) | (r << 16) | (g << 8) | b;
    }

    private static int composeOver(int base, int overlay) {
        int inverse = 255 - (overlay >>> 24);
        int a = (overlay >>> 24) + div255Round((base >>> 24) * inverse);
        int r = div255Round(((overlay >>> 16) & 255) * 255 + ((base >>> 16) & 255) * inverse);
        int g = div255Round(((overlay >>> 8) & 255) * 255 + ((base >>> 8) & 255) * inverse);
        int b = div255Round((overlay & 255) * 255 + (base & 255) * inverse);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    @Override
    public void dispose() {
        fallback.dispose();
    }
}
