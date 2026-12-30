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

package org.glavo.purefx.benchmarks;

import com.sun.javafx.font.FontStrike;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.geom.Path2D;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.scene.text.GlyphList;
import com.sun.javafx.text.PrismTextLayout;
import com.sun.prism.BasicStroke;
import com.sun.prism.Graphics;
import com.sun.prism.Texture;
import com.sun.prism.paint.Color;
import com.sun.prism.paint.Gradient;
import com.sun.prism.paint.LinearGradient;
import com.sun.prism.paint.RadialGradient;
import com.sun.prism.paint.Stop;
import com.sun.scenario.effect.Color4f;
import org.glavo.purefx.internal.prism.sw.SWRTTexture;
import org.glavo.purefx.internal.prism.sw.SWResourceFactory;
import org.glavo.purefx.internal.prism.sw.effect.Convolution;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

import java.util.List;
import java.util.concurrent.TimeUnit;

/// One JMH caller per fork. Select raster lanes with -Dpurefx.sw.threads=1 or 4.
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Threads(1)
@Fork(1)
public class SoftwareRasterizerBenchmark {
    private static final Color BACKGROUND = new Color(.91f, .93f, .95f, 1);
    private static final Color ACCENT = new Color(.08f, .44f, .76f, 1);
    private static final Color INK = new Color(.11f, .14f, .22f, 1);
    private static final Color OVERLAY = new Color(.11f, .14f, .22f, .55f);

    @State(Scope.Thread)
    public static class Frame {
        final SWResourceFactory factory = new SWResourceFactory(null);
        final SWRTTexture target;
        final Graphics graphics;
        final int[] pixels;

        public Frame() {
            this(1920, 1080);
        }

        Frame(int width, int height) {
            target = texture(width, height);
            graphics = target.createGraphics();
            pixels = target.getPixels();
        }

        final SWRTTexture texture(int width, int height) {
            return factory.createRTTexture(width, height, Texture.WrapMode.CLAMP_TO_EDGE);
        }

        final int finish(int offset) {
            graphics.sync();
            return pixels[offset];
        }

        @TearDown
        public void dispose() {
            target.dispose();
            factory.dispose();
        }
    }

    @State(Scope.Thread)
    public static class Cards extends Frame {
        final SWRTTexture cards = texture(1910, 1070);
        final SWRTTexture shadow = texture(1920, 1080);
        final Graphics layer = cards.createGraphics();
        final int[] mask = cards.getPixels();
        final int[] scratch = new int[1920 * 1070];
        final int[] tinted = shadow.getPixels();
        final Convolution blur = new Convolution();
        final Color4f tint = new Color4f(0, 0, 0, .34f);
        final GlyphList label;
        final FontStrike strike;

        public Cards() {
            var font = PrismFontFactory.getFontFactory().createFont("System", false, false, 18);
            strike = font.getStrike(BaseTransform.IDENTITY_TRANSFORM);
            var layout = new PrismTextLayout(0);
            layout.setContent("Project activity", font);
            label = layout.getRuns()[0];
        }

        @Override
        public void dispose() {
            shadow.dispose();
            cards.dispose();
            super.dispose();
        }
    }

    @Benchmark
    public int cardWall1080p(Cards state) {
        var layer = state.layer;
        layer.clear();
        layer.setPaint(Color.WHITE);
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 8; col++) {
                layer.fillRoundRect(12 + 238 * col, 12 + 178 * row, 218, 148, 24, 24);
            }
        }
        layer.sync();
        state.blur.box(state.mask, 1910, 1070, 1910, state.scratch, 1920, true, 11, Color4f.BLACK);
        state.blur.box(state.scratch, 1920, 1070, 1920, state.tinted, 1920, false, 11, state.tint);

        var g = state.graphics;
        g.clear(BACKGROUND);
        g.drawTexture(state.shadow, 0, 0, 1920, 1080);
        g.drawTexture(state.cards, 5, 2, 1910, 1070);
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 8; col++) {
                int x = 35 + 238 * col;
                int y = 50 + 178 * row;
                g.setPaint(INK);
                g.drawString(state.label, state.strike, x, y, null, 0, 0);
                g.setPaint(BACKGROUND);
                g.fillRoundRect(x, y + 56, 176, 8, 8, 8);
                g.setPaint(ACCENT);
                g.fillRoundRect(x, y + 56, 44 + 16 * col, 8, 8, 8);
            }
        }
        return state.finish(110 * 1920 + 48);
    }

    @State(Scope.Thread)
    public static class Partial extends Frame {
        final Rectangle caret = new Rectangle(1919, 1073, 2, 26);
        final Rectangle control = new Rectangle(1812, 1054, 216, 52);
        boolean blink;

        public Partial() {
            super(3840, 2160);
            graphics.clear(BACKGROUND);
            graphics.sync();
        }
    }

    @Benchmark
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    public int caret4K(Partial state) {
        state.blink = !state.blink;
        state.graphics.setClipRect(state.caret);
        state.graphics.setPaint(state.blink ? INK : BACKGROUND);
        state.graphics.fillRect(1919, 1073, 2, 26);
        return state.finish(1080 * 3840 + 1920);
    }

    @Benchmark
    @OutputTimeUnit(TimeUnit.MICROSECONDS)
    public int control4K(Partial state) {
        state.blink = !state.blink;
        state.graphics.setClipRect(state.control);
        state.graphics.clear(BACKGROUND);
        state.graphics.setPaint(state.blink ? ACCENT : INK);
        state.graphics.fillRoundRect(1812, 1054, 216, 52, 16, 16);
        return state.finish(1080 * 3840 + 1920);
    }

    @State(Scope.Thread)
    public static class Paths extends Frame {
        final Path2D[] traces = new Path2D[12];
        final BasicStroke stroke = new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                10, new float[] { 12, 6, 3, 4 }, 0);
        int index;

        public Paths() {
            for (int row = 0; row < traces.length; row++) {
                var path = traces[row] = new Path2D();
                int y = 45 + row * 90;
                path.moveTo(12, y);
                for (int x = 12; x < 1908; x += 48) {
                    path.curveTo(x + 12, y - 68, x + 36, y + 68, x + 48, y);
                }
            }
        }
    }

    @Benchmark
    public int dashedPaths1080p(Paths state) {
        var g = state.graphics;
        g.clear(Color.WHITE);
        g.setStroke(state.stroke);
        g.setPaint(ACCENT);
        for (var trace : state.traces)
            g.draw(trace);
        return state.finish(45 * 1920 + 12);
    }

    @Benchmark
    public int dashedPathsFractionalTranslation1080p(Paths state) {
        state.graphics.setTransform(1, 0, 0, 1, (state.index++ & 255) / 32.0, 0);
        return dashedPaths1080p(state);
    }

    @Benchmark
    public int dashedPathsIntegerTranslation1080p(Paths state) {
        state.graphics.setTransform(1, 0, 0, 1, state.index++ & 255, 0);
        return dashedPaths1080p(state);
    }

    @State(Scope.Thread)
    public static class Gradients extends Frame {
        final List<Stop> stops = List.of(new Stop(INK, 0), new Stop(ACCENT, .53f), new Stop(BACKGROUND, 1));
        final LinearGradient linear = new LinearGradient(0, 0, 620, 380, BaseTransform.IDENTITY_TRANSFORM,
                false, Gradient.REFLECT, stops);
        final RadialGradient radial = new RadialGradient(1440, 540, 20, .28f, 460,
                BaseTransform.IDENTITY_TRANSFORM, false, Gradient.PAD, stops);
    }

    @Benchmark
    public int gradients1080p(Gradients state) {
        state.graphics.setPaint(state.linear);
        state.graphics.fillRect(0, 0, 960, 1080);
        state.graphics.setPaint(state.radial);
        state.graphics.fillRect(960, 0, 960, 1080);
        return state.finish(540 * 1920 + 1440);
    }

    @State(Scope.Thread)
    public static class Images extends Frame {
        final SWRTTexture source = texture(1920, 1080);

        public Images() {
            source.setLinearFiltering(true);
            var data = source.getPixels();
            for (int y = 0; y < 1080; y++) {
                for (int x = 0; x < 1920; x++) {
                    data[y * 1920 + x] = 0xff000000 | (x & 255) << 16 | (y & 255) << 8 | ((x ^ y) & 255);
                }
            }
        }

        @Override
        public void dispose() {
            source.dispose();
            super.dispose();
        }
    }

    @State(Scope.Thread)
    public static class Shadow extends Frame {
        final Convolution blur = new Convolution();
        final Color4f tint = new Color4f(0, 0, 0, .34f);
        final int[] mask = new int[1920 * 1070];

        public Shadow() {
            for (int y = 0; y < 1070; y++) {
                for (int x = 0; x < 1920; x++) {
                    mask[y * 1920 + x] = (x % 240 < 200 && y % 180 < 140) ? 0xff000000 : 0;
                }
            }
        }
    }

    @Benchmark
    public int verticalShadow1080p(Shadow state) {
        state.blur.box(state.mask, 1920, 1070, 1920, state.pixels, 1920, false, 11, state.tint);
        return state.pixels[540 * 1920 + 960];
    }

    @Benchmark
    public int translucentFill1080p(Frame state) {
        state.graphics.setPaint(OVERLAY);
        state.graphics.fillRect(0, 0, 1920, 1080);
        return state.finish(540 * 1920 + 960);
    }

    @Benchmark
    public int imageAligned(Images state) {
        state.graphics.drawTexture(state.source, 0, 0, 1920, 1080);
        return state.finish(540 * 1920 + 960);
    }

    @Benchmark
    public int imageFaded(Images state) {
        state.graphics.setExtraAlpha(.6f);
        state.graphics.drawTexture(state.source, 0, 0, 1920, 1080);
        return state.finish(540 * 1920 + 960);
    }

    @Benchmark
    public int imageFadedOffset(Images state) {
        state.graphics.setExtraAlpha(.6f);
        state.graphics.drawTexture(state.source, 5, 7, 1915, 1073);
        return state.finish(540 * 1920 + 960);
    }

    @Benchmark
    public int imageRotated(Images state) {
        state.graphics.setTransform(.8, .6, -.6, .8, 960, 540);
        state.graphics.drawTexture(state.source, -960, -540, 1920, 1080);
        return state.finish(540 * 1920 + 960);
    }

    @Benchmark
    public int imageBicubicReduction(Images state) {
        // Non-integral reduction exercises cubic reconstruction after area filtering.
        state.graphics.drawTexture(state.source, 0, 0, 560, 315, 0, 0, 1920, 1080);
        return state.finish(157 * 1920 + 280);
    }
}
