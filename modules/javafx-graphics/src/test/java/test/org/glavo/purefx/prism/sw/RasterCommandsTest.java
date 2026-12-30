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

package test.org.glavo.purefx.prism.sw;

import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.prism.BasicStroke;
import com.sun.prism.CompositeMode;
import com.sun.prism.Graphics;
import com.sun.prism.Image;
import com.sun.prism.PixelFormat;
import com.sun.prism.Texture;
import com.sun.prism.Texture.WrapMode;
import com.sun.prism.paint.Color;
import com.sun.prism.paint.Gradient;
import com.sun.prism.paint.ImagePattern;
import com.sun.prism.paint.LinearGradient;
import com.sun.prism.paint.RadialGradient;
import com.sun.prism.paint.Stop;
import org.glavo.purefx.internal.prism.sw.IntDamageRegion;
import org.glavo.purefx.internal.prism.sw.PathCoverageCache;
import org.glavo.purefx.internal.prism.sw.SWRTTexture;
import org.glavo.purefx.internal.prism.sw.SWResourceFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RasterCommandsTest {
    private static final int RED = 0xffff0000, GREEN = 0xff00ff00, BLUE = 0xff0000ff, WHITE = 0xffffffff;
    private static final List<Stop> STOPS = List.of(new Stop(Color.RED, 0), new Stop(Color.BLUE, 1));
    private final SWResourceFactory factory = new SWResourceFactory(null);
    private final List<Texture> textures = new ArrayList<>();

    @AfterEach
    void dispose() {
        textures.forEach(Texture::dispose);
        factory.dispose();
    }

    private SWRTTexture target(int w, int h) {
        var target = factory.createRTTexture(w, h, WrapMode.CLAMP_TO_EDGE);
        textures.add(target);
        return target;
    }

    private Texture source(WrapMode wrap, int width, int... pixels) {
        Texture texture = factory.createTexture(PixelFormat.INT_ARGB_PRE, Texture.Usage.DYNAMIC,
                wrap, width, pixels.length / width);
        textures.add(texture);
        upload(texture, pixels);
        return texture;
    }

    private static void upload(Texture texture, int... pixels) {
        int width = texture.getContentWidth();
        texture.update(IntBuffer.wrap(pixels), PixelFormat.INT_ARGB_PRE, 0, 0, 0, 0,
                width, texture.getContentHeight(), width * Integer.BYTES, false);
    }

    @Test
    void zeroWidthStrokesLeaveTheBackgroundIntact() {
        var output = target(30, 10);
        var g = output.createGraphics();
        g.setStroke(new BasicStroke(0, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10));
        g.setPaint(Color.WHITE);
        g.fillRect(0, 0, 30, 10);
        g.setPaint(Color.RED);
        g.drawRect(0, 0, 10, 10);
        g.drawRoundRect(10, 0, 10, 10, 4, 4);
        g.drawEllipse(20, 0, 10, 10);
        g.drawLine(0, 5, 30, 5);
        int[] expected = new int[300];
        Arrays.fill(expected, WHITE);
        assertArrayEquals(expected, output.getPixels());
    }

    @Test
    void deferredDrawsSurviveEffectTextureReuseAcrossScreens() {
        var other = new SWResourceFactory(null);
        var effect = other.createRTTexture(1, 1, WrapMode.CLAMP_TO_ZERO);
        try {
            var output = target(2, 1);
            var graphics = output.createGraphics();
            effect.getPixels()[0] = GREEN;
            graphics.drawTexture(effect, 0, 0, 1, 1);
            effect.getPixels()[0] = RED;
            graphics.blit(effect, output, 0, 0, 1, 1, 1, 0, 2, 1);
            effect.getPixels()[0] = BLUE;
            assertArrayEquals(new int[] {GREEN, RED}, output.getPixels());
        } finally {
            effect.dispose();
            other.dispose();
        }
    }

    @Test
    void compositeModesRespectExtraAlphaAndCoverage() {
        var target = target(7, 1);
        Graphics g = target.createGraphics();
        g.clear(Color.BLUE);
        g.setExtraAlpha(128f / 255);
        g.setPaint(Color.RED);
        g.setCompositeMode(CompositeMode.SRC_OVER);
        g.fillRect(0, 0, 1, 1);
        g.setCompositeMode(CompositeMode.SRC);
        g.fillRect(1, 0, 1, 1);
        g.setCompositeMode(CompositeMode.ADD);
        g.fillRect(2, 0, 1, 1);
        g.setCompositeMode(CompositeMode.DST_OUT);
        g.fillRect(3, 0, 1, 1);
        g.setCompositeMode(CompositeMode.CLEAR);
        g.fillRect(4, 0, 1.5f, 1);
        g.setExtraAlpha(1);
        g.setCompositeMode(CompositeMode.SRC);
        g.fillRect(6.5f, 0, .5f, 1);
        assertArrayEquals(new int[] { 0xff80007f, 0x80800000, 0xff8000ff, 0x7f00007f, 0, 0x7f00007f, 0xff80007f },
                target.getPixels());
    }

    @Test
    void translucentFillsMatchRoundedChannelBlending() {
        int width = 259;
        var output = target(width, 256);
        var g = output.createGraphics();
        int[] expected = new int[width * 256];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (i & 255) * 0x01010101;
        }
        System.arraycopy(expected, 0, output.getPixels(), 0, expected.length);
        g.setPaint(Color.RED);
        for (int a = 0; a < 256; a++) {
            g.setExtraAlpha(a / 255f);
            g.fillRect(1, a, 257, 1);
            for (int x = 1; x < 258; x++) {
                int p = a * width + x;
                expected[p] = a * 0x01010000 + scaleChannels(expected[p], 255 - a);
            }
        }
        assertArrayEquals(expected, output.getPixels());
    }

    @Test
    void alignedImagesRespectClipOffsetsAndSeparateRoundingSteps() {
        int width = 71;
        int height = 37;
        int[] data = new int[width * height];
        for (int i = 0; i < data.length; i++) {
            data[i] = scaleChannels(0xff28c3f7, i & 255);
        }
        var image = source(WrapMode.CLAMP_TO_EDGE, width, data);
        var output = target(width, height);
        var g = output.createGraphics();
        g.setClipRect(new Rectangle(3, 2, 65, 34));
        for (var mode : List.of(CompositeMode.SRC, CompositeMode.SRC_OVER)) {
            g.setCompositeMode(mode);
            for (int offset : new int[] { 0, 2 }) {
                for (int alpha : new int[] { 0, 1, 128, 254, 255 }) {
                    int[] expected = new int[data.length];
                    Arrays.fill(expected, 0x98783121);
                    System.arraycopy(expected, 0, output.getPixels(), 0, expected.length);
                    g.setExtraAlpha(alpha / 255f);
                    g.drawTexture(image, offset, 0, width - offset, height);
                    for (int y = 2; y < 36; y++) {
                        for (int x = 3; x < 68; x++) {
                            int p = y * width + x;
                            int src = scaleChannels(data[p - offset], alpha);
                            expected[p] = mode == CompositeMode.SRC ? src
                                    : src + scaleChannels(expected[p], 255 - (src >>> 24));
                        }
                    }
                    assertArrayEquals(expected, output.getPixels(), mode + " offset=" + offset + " alpha=" + alpha);
                }
            }
        }
    }

    private static int scaleChannels(int pixel, int alpha) {
        int result = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int value = (pixel >>> shift) & 255;
            result |= ((value * alpha + 127) / 255) << shift;
        }
        return result;
    }

    @Test
    void solidRoundRectanglesMatchConstantGradientsAcrossTileEdges() {
        var solid = target(205, 139);
        var gradient = target(205, 139);
        var red = new LinearGradient(0, 0, 205, 0, null, false, Gradient.PAD,
                List.of(new Stop(Color.RED, 0), new Stop(Color.RED, 1)));
        for (var mode : List.of(CompositeMode.SRC, CompositeMode.SRC_OVER, CompositeMode.CLEAR)) {
            for (var output : List.of(solid, gradient)) {
                var g = output.createGraphics();
                g.clear(Color.BLUE);
                g.setCompositeMode(mode);
                g.setExtraAlpha(.7f);
                g.setPaint(output == solid ? Color.RED : red);
                g.fillRoundRect(1.25f, 2.5f, 201.5f, 134, 78, 40);
                g.setStroke(new BasicStroke(5, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1));
                g.drawRoundRect(16, 15, 168, 107, 35, 56);
            }
            assertArrayEquals(gradient.getPixels(), solid.getPixels(), mode.toString());
        }
    }

    @Test
    void roundShapesHaveAntialiasedEdgesAndHollowStrokes() {
        var target = target(64, 16);
        Graphics g = target.createGraphics();
        g.setPaint(Color.WHITE);
        g.fillRoundRect(0, 0, 16, 16, 12, 12);
        g.fillEllipse(16, 0, 16, 16);
        g.setStroke(new BasicStroke(2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1));
        g.drawEllipse(33, 1, 14, 14);
        g.setAntialiasedShape(false);
        g.fillEllipse(48, 0, 16, 16);
        int[] p = target.getPixels();
        assertEquals(0, p[0]);
        assertEquals(WHITE, p[8]);
        assertPartialWhite(p[64 + 1]);
        assertEquals(0, p[16]);
        assertPartialWhite(p[2 * 64 + 18]);
        assertEquals(WHITE, p[8 * 64 + 24]);
        assertEquals(WHITE, p[40]);
        assertEquals(0, p[8 * 64 + 40]);
        assertEquals(WHITE, p[2 * 64 + 50]);
    }

    private static void assertPartialWhite(int pixel) {
        int alpha = pixel >>> 24;
        assertTrue(alpha > 0 && alpha < 255);
        assertEquals(alpha * 0x01010101, pixel);
    }

    @Test
    void gradientsUsePixelCentersAndFoldNegativeAndPositiveOffsets() {
        var target = target(9, 4);
        Graphics g = target.createGraphics();
        int[] spread = { Gradient.PAD, Gradient.REPEAT, Gradient.REFLECT };
        for (int y = 0; y < spread.length; y++) {
            g.setPaint(new LinearGradient(2.5f, 0, 6.5f, 0, null, false, spread[y], STOPS));
            g.fillRect(0, y, 9, 1);
        }
        g.setPaint(new RadialGradient(4.5f, 3.5f, 0, 0, 4, null, false, Gradient.PAD, STOPS));
        g.fillRect(0, 3, 9, 1);
        int[] p = target.getPixels();
        assertEquals(RED, p[1]);
        assertEquals(0xff800080, p[4]);
        assertEquals(BLUE, p[7]);
        assertEquals(0xff4000bf, p[9 + 1]);
        assertEquals(0xffbf0040, p[9 + 7]);
        assertEquals(0xffbf0040, p[18 + 1]);
        assertEquals(0xff4000bf, p[18 + 7]);
        assertEquals(BLUE, p[27]);
        assertEquals(RED, p[27 + 4]);
        assertEquals(0xff800080, p[27 + 6]);
    }

    @Test
    void imagePatternRepeatsInLocalCoordinates() {
        var target = target(6, 1);
        Graphics g = target.createGraphics();
        var image = Image.fromIntArgbPreData(new int[] { RED, BLUE }, 2, 1);
        g.setPaint(new ImagePattern(image, 0, 0, 2, 1, false, false));
        g.translate(1, 0);
        g.fillRect(-1, 0, 6, 1);
        assertArrayEquals(new int[] { BLUE, RED, BLUE, RED, BLUE, RED }, target.getPixels());
    }

    @Test
    void shortTextureOverloadCropsOversizedBackingStoreWithoutScaling() {
        var target = target(4, 3);
        Graphics g = target.createGraphics();
        g.clear(Color.WHITE);
        int[] padded = new int[64 * 32];
        Arrays.fill(padded, BLUE);
        padded[0] = RED;
        padded[1] = GREEN;
        padded[64] = 0;
        padded[65] = 0x80800000;
        Texture src = source(WrapMode.CLAMP_TO_EDGE, 64, padded);
        src.setLinearFiltering(true);
        g.setCompositeMode(CompositeMode.SRC);
        g.drawTexture(src, 1, 1, 2, 2);
        assertArrayEquals(new int[] {
            WHITE, WHITE, WHITE, WHITE,
            WHITE, RED, GREEN, WHITE,
            WHITE, 0, 0x80800000, WHITE
        }, target.getPixels());
    }

    @Test
    void alignedTexturesApplyOpacityBeforeCompositing() {
        var target = target(4, 2);
        Graphics g = target.createGraphics();
        g.clear(Color.BLUE);
        Texture src = source(WrapMode.CLAMP_TO_EDGE, 2, RED, 0x80800000);
        g.setExtraAlpha(128f / 255);
        g.drawTexture(src, 0, 0, 2, 1);
        g.setCompositeMode(CompositeMode.SRC);
        g.drawTexture(src, 2, 0, 2, 1);
        g.setExtraAlpha(0);
        g.drawTexture(src, 2, 1, 2, 1);
        g.setCompositeMode(CompositeMode.SRC_OVER);
        g.drawTexture(src, 0, 1, 2, 1);
        assertArrayEquals(new int[] { 0xff80007f, 0xff4000bf, 0x80800000, 0x40400000,
            BLUE, BLUE, 0, 0 }, target.getPixels());
    }

    @Test
    void textureCommandsCaptureFilteringAndWrapAtSubmission() {
        var target = target(4, 4);
        Graphics g = target.createGraphics();
        Texture edge = source(WrapMode.CLAMP_TO_EDGE, 2, RED, BLUE);
        Texture repeat = source(WrapMode.REPEAT, 2, RED, BLUE);
        Texture zero = source(WrapMode.CLAMP_TO_ZERO, 2, RED, BLUE);
        edge.setLinearFiltering(false);
        g.drawTexture(edge, 0, 0, 4, 1, 0, 0, 2, 1);
        edge.setLinearFiltering(true);
        g.drawTexture(edge, 0, 1, 4, 2, 0, 0, 2, 1);
        g.drawTexture(repeat, 0, 2, 4, 3, -1, 0, 3, 1);
        g.drawTexture(zero, 0, 3, 4, 4, -1, 0, 3, 1);
        assertArrayEquals(new int[] {
            RED, RED, BLUE, BLUE,
            RED, 0xffbf0040, 0xff4000bf, BLUE,
            BLUE, RED, BLUE, RED,
            0, RED, BLUE, 0
        }, target.getPixels());
    }

    @Test
    void axisAlignedStrokesHonorButtAndSquareCaps() {
        var target = target(5, 3);
        Graphics g = target.createGraphics();
        g.setPaint(Color.RED);
        g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1));
        g.drawLine(4, .5f, 1, .5f);
        g.setPaint(Color.GREEN);
        g.setStroke(new BasicStroke(1, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER, 1));
        g.drawLine(2.5f, .5f, 2.5f, 2.5f);
        assertArrayEquals(new int[] {
            0, RED, GREEN, RED, 0,
            0, 0, GREEN, 0, 0,
            0, 0, GREEN, 0, 0
        }, target.getPixels());
    }

    @Test
    void rawTextureCoordinatesSupportReflectionRotationAndVerticalOpacity() {
        var target = target(6, 2);
        Graphics g = target.createGraphics();
        Texture quad = source(WrapMode.CLAMP_TO_EDGE, 2, RED, GREEN, BLUE, WHITE);
        g.drawTextureRaw(quad, 0, 0, 2, 2, 1, 0, 0, 1);
        g.drawMappedTextureRaw(quad, 2, 0, 4, 2, 0, 1, 0, 0, 1, 1, 1, 0);
        g.drawTextureVO(quad, 0, 1, 4, 0, 6, 2, 0, 0, 2, 2);
        assertArrayEquals(new int[] {
            GREEN, RED, BLUE, RED, 0x40400000, 0x40004000,
            WHITE, BLUE, WHITE, GREEN, 0xbf0000bf, 0xbfbfbfbf
        }, target.getPixels());
    }

    @Test
    void nineSlicePreservesCornersAndStretchesCenter() {
        var target = target(5, 4);
        Graphics g = target.createGraphics();
        Texture src = source(WrapMode.CLAMP_TO_EDGE, 3,
                RED, GREEN, BLUE,
                GREEN, WHITE, RED,
                BLUE, RED, GREEN);
        src.setLinearFiltering(false);
        g.drawTexture9Slice(src, 0, 0, 5, 4, 0, 0, 3, 3, 1, 1, 4, 3, 1, 1, 2, 2);
        assertArrayEquals(new int[] {
            RED, GREEN, GREEN, GREEN, BLUE,
            GREEN, WHITE, WHITE, WHITE, RED,
            GREEN, WHITE, WHITE, WHITE, RED,
            BLUE, RED, RED, RED, GREEN
        }, target.getPixels());
    }

    @Test
    void minificationFiltersImpulsesAndInvalidatesReducedPixelsAfterUpload() {
        var target = target(4, 2);
        Graphics g = target.createGraphics();
        Texture impulse = source(WrapMode.CLAMP_TO_EDGE, 6, 0, 0, WHITE, 0, 0, 0);
        impulse.setLinearFiltering(true);
        g.drawTexture(impulse, 0, 0, 4, 1, 0, 0, 6, 1);
        int[] data = new int[8 * 4];
        data[0] = WHITE;
        data[4] = RED;
        Texture reduced = source(WrapMode.CLAMP_TO_EDGE, 8, data);
        reduced.setLinearFiltering(true);
        g.drawTexture(reduced, 0, 1, 2, 2, 0, 0, 8, 4);
        Arrays.fill(data, BLUE);
        upload(reduced, data);
        g.drawTexture(reduced, 2, 1, 4, 2, 0, 0, 8, 4);
        // At x = 1.75 the Catmull-Rom weight of the impulse is 0.8671875.
        assertArrayEquals(new int[] { 0, 0xdddddddd, 0, 0, 0x10101010, 0x10100000, BLUE, BLUE },
                target.getPixels());
    }

    @Test
    void sourceWritesCannotOvertakeQueuedReads() {
        var target = target(4, 1);
        var offscreen = target(1, 1);
        Graphics g = target.createGraphics();
        Graphics other = offscreen.createGraphics();
        Texture texture = source(WrapMode.CLAMP_TO_EDGE, 1, RED);
        g.drawTexture(texture, 0, 0, 1, 1);
        upload(texture, GREEN);
        g.drawTexture(texture, 1, 0, 1, 1);
        other.clear(Color.BLUE);
        g.drawTexture(offscreen, 2, 0, 1, 1);
        other.clear(Color.WHITE);
        g.drawTexture(offscreen, 3, 0, 1, 1);
        assertArrayEquals(new int[] { RED, GREEN, BLUE, WHITE }, target.getPixels());
    }

    @Test
    void selfSamplingSnapshotsAcrossTileBoundaries() {
        var target = target(67, 1);
        Graphics g = target.createGraphics();
        g.clear(Color.BLUE);
        g.setPaint(Color.RED);
        g.fillRect(30, 0, 2, 1);
        g.drawTexture(target, 1, 0, 67, 1, 0, 0, 66, 1);
        g.drawTexture(target, 33, 0, 67, 1, 0, 0, 34, 1);
        int[] expected = new int[67];
        Arrays.fill(expected, BLUE);
        expected[31] = expected[32] = expected[64] = expected[65] = RED;
        assertArrayEquals(expected, target.getPixels());
    }

    @Test
    void clipStaysInDeviceCoordinatesAcrossTransformChanges() {
        var target = target(5, 4);
        Graphics g = target.createGraphics();
        g.setClipRect(new Rectangle(2, 1, 2, 2));
        g.setTransform(0, 1, -1, 0, 4, 0);
        g.setPaint(Color.RED);
        g.fillRect(0, 0, 3, 4);
        g.setClipRect(null);
        g.setTransform(BaseTransform.IDENTITY_TRANSFORM);
        g.setPaint(Color.GREEN);
        g.fillRect(0, 0, 1, 1);
        assertArrayEquals(new int[] {
            GREEN, 0, 0, 0, 0,
            0, 0, RED, RED, 0,
            0, 0, RED, RED, 0,
            0, 0, 0, 0, 0
        }, target.getPixels());
    }

    @Test
    void damageUnionsHalfOpenRectanglesAndResetsBetweenFrames() {
        var damage = new IntDamageRegion();
        var bounds = new Rectangle();
        damage.add(0, 0, 0, 10);
        assertTrue(damage.isEmpty());
        damage.add(31, 4, 33, 9);
        damage.add(2, 7, 25, 32);
        damage.add(0, 0, 64, 0);
        damage.copyTo(bounds);
        assertEquals(new Rectangle(2, 4, 31, 28), bounds);
        damage.clear();
        assertTrue(damage.isEmpty());
        damage.add(64, 0, 65, 1);
        damage.copyTo(bounds);
        assertEquals(new Rectangle(64, 0, 1, 1), bounds);
    }

    @Test
    void singleImageStripsMatchTiledDrawsWithDifferentStrides() {
        int width = 283;
        int height = 265;
        var input = target(width + 5, height + 3);
        int[] pixels = input.getPixels();
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = scaleChannels(0xff26b97a, i & 255);
        }
        var whole = target(width, height);
        var tiled = target(width, height);
        var g = whole.createGraphics();
        var reference = tiled.createGraphics();
        for (var graphics : List.of(g, reference)) {
            graphics.clear(Color.BLUE);
            graphics.sync();
            graphics.setExtraAlpha(.6f);
            graphics.setClipRect(new Rectangle(3, 4, width - 6, height - 8));
            graphics.drawTexture(input, -2, -1, width + 5, height + 3);
        }
        // Keep both commands in the same batch to exercise tile binning.
        reference.setPaint(Color.TRANSPARENT);
        reference.fillRect(5, 5, 1, 1);
        assertArrayEquals(tiled.getPixels(), whole.getPixels());
    }

    @Test
    void translatedStrokesRecoverClippedEdgesAndKeepSubpixelCoverage() {
        var trace = new Path2D();
        trace.moveTo(3, 10);
        for (int x = 3; x < 123; x += 6)
            trace.curveTo(x + 1, 2, x + 5, 18, x + 6, 10);
        var stroke = new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                10, new float[] { 7, 3 }, 0);
        var output = target(85, 19);
        var g = output.createGraphics();
        g.setPaint(Color.WHITE);
        g.setStroke(stroke);
        var cache = new PathCoverageCache();
        for (double phase : new double[] { 0, .25, .875 }) {
            var mask = cache.get(trace, stroke, BaseTransform.getTranslateInstance(phase, .5), 130, 24, true);
            for (int shift : new int[] { 0, -42, 5, -3, 130, -17 }) {
                int dy = shift % 4;
                g.clear();
                g.setTransform(1, 0, 0, 1, shift + phase, dy + .5);
                g.draw(trace);
                int[] pixels = output.getPixels();
                for (int y = 0; y < 19; y++) {
                    for (int x = 0; x < 85; x++)
                        assertEquals(mask.alpha(x - shift, y - dy), pixels[y * 85 + x] >>> 24);
                }
            }
        }
    }

    @Test
    void repeatedMasksInOneBatchKeepDeviceSpacePaintAndDrawOrder() {
        var output = target(92, 65);
        var g = output.createGraphics();
        var path = new Path2D();
        path.moveTo(0, 0);
        for (int x = 1; x <= 40; x++)
            path.lineTo(x, 0);
        path.lineTo(40, 34);
        path.lineTo(0, 34);
        path.closePath();
        g.setPaint(Color.RED);
        g.fill(path);
        g.setTransform(1, 0, 0, 1, 13, 3);
        g.setPaint(Color.BLUE);
        g.fill(path);
        g.setTransform(1, 0, 0, 1, 35, 27);
        g.setPaint(new LinearGradient(0, 0, 40, 0, null, false, Gradient.PAD, STOPS));
        g.fill(path);
        int[] actual = output.getPixels();
        var reference = target(92, 65);
        var r = reference.createGraphics();
        r.setPaint(Color.RED);
        r.fillRect(0, 0, 40, 34);
        r.setPaint(Color.BLUE);
        r.fillRect(13, 3, 40, 34);
        r.setPaint(new LinearGradient(35, 27, 75, 27, null, false, Gradient.PAD, STOPS));
        r.fillRect(35, 27, 40, 34);
        assertArrayEquals(reference.getPixels(), actual);
    }

    @Test
    void batchedPathsSnapshotGeometryStrokeTransformAndClip() {
        var batched = target(97, 65);
        var immediate = target(97, 65);
        drawPaths(batched.createGraphics(), false);
        factory.trimScratchMemory();
        drawPaths(immediate.createGraphics(), true);
        assertTrue(Arrays.stream(immediate.getPixels()).anyMatch(pixel -> pixel != 0));
        assertArrayEquals(immediate.getPixels(), batched.getPixels());
    }

    private static void drawPaths(Graphics g, boolean sync) {
        var path = new Path2D();
        float[] dash = { 3, 2 };
        var stroke = new BasicStroke(2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 10, dash, 0);
        g.setStroke(stroke);
        for (int i = 0; i < 20; i++) {
            path.reset();
            path.moveTo(-2, 0);
            for (int j = 1; j <= 24; j++)
                path.lineTo(4 * j, (j + i) % 7 + (j & 1) * 6);
            dash[0] = 1 + i % 5;
            g.setTransform(1, 0, .125, 1, i % 3, i * 2.5);
            g.setClipRect(new Rectangle(i, i, 72, 38));
            g.setPaint((i & 1) == 0 ? Color.RED : Color.BLUE);
            if ((i & 2) == 0)
                g.draw(path);
            else
                g.fill(path);
            if (sync)
                g.sync();
        }
        path.reset();
        dash[0] = 20;
        g.setTransform(BaseTransform.IDENTITY_TRANSFORM);
        g.setClipRect(null);
    }

    @Test
    void largeBatchesMatchSerialStripsAcrossTileAndCommandBoundaries() {
        int width = 271, height = 261;
        var whole = target(width, height);
        var strips = target(width, height);
        drawScene(whole.createGraphics());
        factory.trimScratchMemory();
        Graphics g = strips.createGraphics();
        for (int y = 0; y < height; y += 31) {
            g.setClipRect(new Rectangle(0, y, width, Math.min(31, height - y)));
            drawScene(g);
            g.sync();
        }
        assertArrayEquals(strips.getPixels(), whole.getPixels());
    }

    private static void drawScene(Graphics g) {
        g.setPaint(Color.BLUE);
        g.fillRect(0, 0, 271, 261);
        g.setPaint(new LinearGradient(0, 0, 1, 1, null, true, Gradient.PAD, STOPS));
        g.fillRoundRect(1, 3, 270, 258, 42, 36);
        g.setExtraAlpha(.4f);
        for (int i = 0; i < 270; i++) {
            g.setPaint((i & 1) == 0 ? Color.WHITE : Color.RED);
            g.fillRect(i, i % 11, 5, 248);
        }
        g.setExtraAlpha(1);
        g.setPaint(Color.GREEN);
        g.fillRect(32, 64, 64, 32);
        var path = new Path2D();
        path.moveTo(0, 261);
        path.lineTo(135, 0);
        path.lineTo(271, 261);
        path.closePath();
        g.setPaint(new Color(1, 1, 1, .25f));
        g.fill(path);
    }

    @Test
    void restoringAnOuterClipPreservesItsBounds() {
        var target = target(4, 1);
        Graphics g = target.createGraphics();
        g.clear(Color.WHITE);
        g.setClipRect(new Rectangle(1, 0, 2, 1));
        Rectangle parent = g.getClipRectNoClone();
        g.setClipRect(new Rectangle(2, 0, 1, 1));
        g.clear(Color.RED);
        g.setClipRect(parent);
        g.clear(Color.BLUE);
        assertArrayEquals(new int[] { WHITE, BLUE, BLUE, WHITE }, target.getPixels());
    }

    @Test
    void readbackFlushesAndReusesAnUnlockedRegion() {
        var target = target(4, 2);
        var g = target.createGraphics();
        g.clear(Color.RED);
        var view = new Rectangle(-1, 1, 3, 1);
        var first = g.readBack(view);
        assertArrayEquals(new int[] { 0, RED, RED }, first.getPixels());
        g.releaseReadBackBuffer(first);
        assertFalse(first.isLocked());
        g.clear(Color.BLUE);
        var second = g.readBack(view);
        assertSame(first, second);
        assertArrayEquals(new int[] { 0, BLUE, BLUE }, second.getPixels());
        g.releaseReadBackBuffer(second);
        factory.trimScratchMemory();
        assertTrue(first.isSurfaceLost());
    }

    @Test
    void blitCopiesBeforeFurtherSourceWritesAndSupportsSubregionReads() {
        var from = target(3, 2);
        var to = target(5, 4);
        var g = from.createGraphics();
        g.clear(Color.RED);
        g.setPaint(Color.BLUE);
        g.fillRect(1, 1, 1, 1);
        g.blit(from, to, 1, 1, 3, 2, 2, 1, 4, 2);
        g.clear();
        var bytes = java.nio.ByteBuffer.allocate(8);
        assertTrue(to.readPixels(bytes, 2, 1, 2, 1));
        assertEquals(0xff0000ff, bytes.getInt());
        assertEquals(0x0000ffff, bytes.getInt());
    }
}
