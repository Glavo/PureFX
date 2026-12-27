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

package test.com.sun.scenario.effect.impl;

import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.Image;
import com.sun.prism.paint.Color;
import com.sun.scenario.effect.AbstractShadow;
import com.sun.scenario.effect.Blend;
import com.sun.scenario.effect.Bloom;
import com.sun.scenario.effect.BoxBlur;
import com.sun.scenario.effect.BoxShadow;
import com.sun.scenario.effect.Color4f;
import com.sun.scenario.effect.ColorAdjust;
import com.sun.scenario.effect.DisplacementMap;
import com.sun.scenario.effect.DropShadow;
import com.sun.scenario.effect.Effect;
import com.sun.scenario.effect.FilterContext;
import com.sun.scenario.effect.FloatMap;
import com.sun.scenario.effect.Flood;
import com.sun.scenario.effect.GaussianBlur;
import com.sun.scenario.effect.GaussianShadow;
import com.sun.scenario.effect.Glow;
import com.sun.scenario.effect.Identity;
import com.sun.scenario.effect.ImageData;
import com.sun.scenario.effect.InnerShadow;
import com.sun.scenario.effect.MotionBlur;
import com.sun.scenario.effect.PerspectiveTransform;
import com.sun.scenario.effect.PhongLighting;
import com.sun.scenario.effect.Reflection;
import com.sun.scenario.effect.SepiaTone;
import com.sun.scenario.effect.impl.HeapImage;
import com.sun.scenario.effect.impl.prism.PrImage;
import com.sun.scenario.effect.light.DistantLight;
import com.sun.scenario.effect.light.PointLight;
import com.sun.scenario.effect.light.SpotLight;
import org.glavo.purefx.internal.prism.sw.PureSWResourceFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SoftwareEffectsTest {
    private static final PureSWResourceFactory FACTORY = new PureSWResourceFactory(null);
    private static final FilterContext CONTEXT = new FilterContext(FACTORY) {};
    private static final Flood RED = new Flood(Color.RED, new RectBounds(0, 0, 32, 24));

    @AfterAll
    static void dispose() {
        FACTORY.dispose();
    }

    @Test
    void rendersEffectGraphsOnSoftwareTextures() {
        int[] pixels = new int[32 * 24];
        Arrays.fill(pixels, 0xff808080);
        Identity image = new Identity(PrImage.create(Image.fromIntArgbPreData(pixels, 32, 24)));
        ColorAdjust adjust = new ColorAdjust();
        adjust.setBrightness(0.2f);
        PerspectiveTransform perspective = new PerspectiveTransform(image);
        perspective.setQuadMapping(1, 0, 31, 0, 32, 24, 0, 24);
        for (Effect effect : new Effect[]{
                RED, image, new Bloom(), new BoxBlur(3, 5, 3), new BoxShadow(5, 3, 2),
                adjust, new DisplacementMap(new FloatMap(4, 4)), new DropShadow(),
                new GaussianBlur(3), new GaussianShadow(4), new Glow(), new InnerShadow(),
                new MotionBlur(4, 0.7f), perspective, new Reflection(), new SepiaTone(),
                new PhongLighting(new DistantLight()), new PhongLighting(new PointLight()),
                new PhongLighting(new SpotLight())}) {
            assertTrue((pixel(effect, null, 12, 10) >>> 24) > 0, effect.getClass().getSimpleName());
        }
        for (Blend.Mode mode : Blend.Mode.values()) {
            Blend blend = new Blend(mode, RED, image);
            assertEquals(mode == Blend.Mode.SRC_OUT ? 0 : 255, pixel(blend, null, 12, 10) >>> 24, mode.name());
        }
    }

    @Test
    void shadowsPreserveContentAndRespectOffsets() {
        for (AbstractShadow.ShadowMode mode : AbstractShadow.ShadowMode.values()) {
            DropShadow drop = new DropShadow();
            drop.setShadowMode(mode);
            drop.setRadius(0);
            drop.setOffsetX(5);
            drop.setOffsetY(-2);
            drop.setColor(Color4f.WHITE);
            assertEquals(0xffff0000, pixel(drop, null, 15, 5), mode.name());
            assertEquals(0xffffffff, pixel(drop, null, 34, -1), mode.name());

            InnerShadow inner = new InnerShadow();
            inner.setShadowMode(mode);
            inner.setRadius(0);
            inner.setOffsetX(5);
            inner.setOffsetY(-2);
            assertEquals(0xff000000, pixel(inner, null, 2, 2), mode.name());
            assertEquals(0xffff0000, pixel(inner, null, 15, 5), mode.name());
            assertEquals(0xff000000, pixel(inner, null, 15, 23), mode.name());
        }
    }

    @Test
    void shadowTilesMeetWithoutSeamsOnPartiallyTransparentContent() {
        Flood input = new Flood(new Color(1, 0, 0, 0.5f), new RectBounds(-3, -7, 268, 243));
        InnerShadow inner = new InnerShadow(input);
        inner.setRadius(0);
        inner.setOffsetX(35);
        DropShadow drop = new DropShadow(input);
        drop.setRadius(0);
        drop.setOffsetX(35);
        int content = pixel(input, null, 2, 2);
        int alpha = content >>> 24;
        int overlap = (alpha * (255 - alpha) + 127) / 255;
        assertEquals(alpha << 24, pixel(inner, null, 31, 24));
        assertEquals(alpha << 24 | (alpha - overlap) << 16, pixel(inner, null, 32, 24));
        assertEquals(content, pixel(drop, null, 31, 24));
        assertEquals(content + (overlap << 24), pixel(drop, null, 32, 24));
    }

    @Test
    void clippingKeepsSamplesNeededForSecondPass() {
        GaussianShadow gaussian = new GaussianShadow();
        gaussian.setHRadius(1);
        gaussian.setVRadius(9);
        BoxShadow box = new BoxShadow(3, 7, 2);
        box.setSpread(0.1f);
        Rectangle clip = new Rectangle(7, 1, 1, 1);
        for (Effect effect : new Effect[]{gaussian, box}) {
            int full = pixel(effect, null, 7, 1);
            assertTrue((full >>> 24) > 0);
            assertEquals(full, pixel(effect, clip, 7, 1));
        }
    }

    @Test
    void partialOpacityDelegatesToTheGeneratedBlendPeer() {
        Blend blend = new Blend(Blend.Mode.SRC_ATOP, RED, new Flood(Color.BLUE, new RectBounds(0, 0, 20, 20)));
        blend.setOpacity(0.5f);
        int result = pixel(blend, null, 4, 4);
        assertEquals(255, result >>> 24);
        assertEquals(127, result >>> 16 & 255, 1);
        assertEquals(127, result & 255, 1);
    }

    private static int pixel(Effect effect, Rectangle clip, int x, int y) {
        ImageData data = effect.filter(CONTEXT, BaseTransform.IDENTITY_TRANSFORM, clip, null, RED);
        try {
            assertTrue(data.validate(CONTEXT), effect.getClass().getSimpleName());
            Rectangle bounds = data.getUntransformedBounds();
            assertTrue(bounds.contains(x, y), () -> effect.getClass().getSimpleName() + " " + bounds);
            HeapImage image = (HeapImage) data.getUntransformedImage();
            return image.getPixelArray()[(y - bounds.y) * image.getScanlineStride() + x - bounds.x];
        } finally {
            data.unref();
        }
    }
}
