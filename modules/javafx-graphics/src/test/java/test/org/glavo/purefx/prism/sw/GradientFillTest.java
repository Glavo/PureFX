/*
 * Copyright (c) 2026 Glavo
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Glavo designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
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

package test.org.glavo.purefx.prism.sw;

import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.Affine2D;
import com.sun.prism.CompositeMode;
import com.sun.prism.Texture;
import com.sun.prism.paint.Color;
import com.sun.prism.paint.Gradient;
import com.sun.prism.paint.LinearGradient;
import com.sun.prism.paint.RadialGradient;
import com.sun.prism.paint.Stop;
import org.glavo.purefx.internal.prism.sw.SWRTTexture;
import org.glavo.purefx.internal.prism.sw.SWResourceFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class GradientFillTest {
    private static final int WIDTH = 275, HEIGHT = 269;
    private static final List<Stop> STOPS = List.of(new Stop(Color.RED, 0), new Stop(Color.WHITE, .53f),
            new Stop(Color.BLUE, 1));
    private final SWResourceFactory factory = new SWResourceFactory(null);
    private final SWRTTexture target = factory.createRTTexture(WIDTH, HEIGHT, Texture.WrapMode.CLAMP_TO_EDGE);

    @AfterEach
    void dispose() {
        target.dispose();
        factory.dispose();
    }

    private int[] render(Gradient gradient, CompositeMode mode) {
        var g = target.createGraphics();
        g.clear();
        g.setClipRect(new Rectangle(3, 5, WIDTH - 7, HEIGHT - 13));
        if (mode != CompositeMode.ADD)
            g.clear(Color.WHITE);
        g.setCompositeMode(mode);
        g.setPaint(gradient);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        return target.getPixels();
    }

    private void check(Gradient gradient) {
        // ADD on a transparent surface samples each pixel without altering its color.
        int[] expected = render(gradient, CompositeMode.ADD).clone();
        assertArrayEquals(expected, render(gradient, CompositeMode.SRC_OVER));
        assertArrayEquals(expected, render(gradient, CompositeMode.SRC));
    }

    @Test
    void linearFillsPreserveRampBoundariesAcrossTiles() {
        for (int spread : new int[] { Gradient.PAD, Gradient.REFLECT, Gradient.REPEAT }) {
            check(new LinearGradient(111.5f, 31, 47.5f, 31, null, false, spread, STOPS));
            check(new LinearGradient(21, 55.5f, 21, 119.5f, null, false, spread, STOPS));
            check(new LinearGradient(.4f, .1f, .71f, .29f, null, true, spread, STOPS));
        }
    }

    @Test
    void radialFillsPreserveOffCenterFociAndReflectedCoordinates() {
        var flip = new Affine2D(-1, 0, 0, 1, WIDTH, 0);
        for (float focus : new float[] { 0, .28f, -1, 1 }) {
            check(new RadialGradient(136.5f, 120.5f, 20, focus, 96, flip, false, Gradient.PAD, STOPS));
            check(new RadialGradient(.3f, .42f, 90, focus, .21f, null, true, Gradient.PAD, STOPS));
        }
        check(new RadialGradient(134, 100, 17, .6f, 57, null, false, Gradient.REFLECT, STOPS));
        check(new RadialGradient(134, 100, Float.NaN, .6f, 57, null, false, Gradient.PAD, STOPS));
    }

    @Test
    void translucentStopsAndExtraAlphaStillBlendWithTheBackground() {
        var g = target.createGraphics();
        g.clear(Color.BLUE);
        g.setPaint(new LinearGradient(0, 0, 8, 0, null, false, Gradient.PAD,
                List.of(new Stop(Color.RED, 0), new Stop(Color.TRANSPARENT, 1))));
        g.fillRect(0, 0, WIDTH, 1);
        g.setExtraAlpha(.5f);
        g.setPaint(new RadialGradient(10.5f, 1.5f, 0, 0, 48, null, false, Gradient.PAD, STOPS));
        g.fillRect(0, 1, WIDTH, 1);
        int[] pixels = target.getPixels();
        assertEquals(0xff0000ff, pixels[64]);
        assertEquals(0xff80007f, pixels[WIDTH + 10]);
    }
}
