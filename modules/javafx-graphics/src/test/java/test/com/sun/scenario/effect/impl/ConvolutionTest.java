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

import com.sun.scenario.effect.Color4f;
import org.glavo.purefx.internal.prism.sw.effect.Convolution;
import org.junit.jupiter.api.Test;

import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class ConvolutionTest {
    private static final int WIDTH = 267;
    private static final int HEIGHT = 249;
    private static final int STRIDE = WIDTH + 13;
    private static final int GUARD = 0x11223344;
    private static final Color4f TINT = new Color4f(1, 0.5f, 0.25f, 0.5f);

    private final Convolution convolution = new Convolution();
    private final int[] source = new int[STRIDE * HEIGHT];

    public ConvolutionTest() {
        Random random = new Random(17);
        for (int i = 0; i < source.length; i++) {
            int alpha = random.nextInt(256);
            source[i] = alpha << 24 | random.nextInt(alpha + 1) << 16
                    | random.nextInt(alpha + 1) << 8 | random.nextInt(alpha + 1);
        }
    }

    @Test
    void boxMatchesDirectSumAcrossTileBoundaries() {
        for (boolean horizontal : new boolean[]{false, true}) {
            for (int kernel : new int[]{1, 5, 63}) {
                int width = horizontal ? WIDTH + kernel - 1 : WIDTH;
                int height = horizontal ? HEIGHT : HEIGHT + kernel - 1;
                int stride = width + 7;
                int[] expected = guarded(stride * height);
                int[] actual = expected.clone();
                convolution.box(source, WIDTH, HEIGHT, STRIDE, actual, stride, horizontal, kernel, null);
                int scale = Integer.MAX_VALUE / (kernel * 255);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int pixel = 0;
                        for (int shift = 0; shift < 32; shift += 8) {
                            int sum = 0;
                            for (int k = 0; k < kernel; k++) {
                                sum += sample(horizontal ? x - k : x, horizontal ? y : y - k, shift);
                            }
                            pixel |= (sum * scale >>> 23) << shift;
                        }
                        expected[y * stride + x] = pixel;
                    }
                }
                assertArrayEquals(expected, actual);
            }
        }
    }

    @Test
    void boxShadowUsesOnlyAlphaAndPremultipliesTint() {
        int[] input = {0xffffffff, 0xff000000, 0xff777777};
        int[] output = new int[5];
        convolution.box(input, 3, 1, 3, output, 5, true, 3, TINT);
        assertArrayEquals(new int[]{0x2a2a150a, 0x55552a15, 0x7f7f3f1f, 0x55552a15, 0x2a2a150a}, output);
    }

    @Test
    void weightedPassHandlesClippedOriginsAndTransparentPadding() {
        FloatBuffer weights = FloatBuffer.wrap(new float[]{0.0625f, 0.25f, 0.375f, 0.25f, 0.0625f});
        int width = WIDTH + 4;
        int height = HEIGHT + 4;
        int stride = width + 3;
        for (boolean horizontal : new boolean[]{false, true}) {
            for (Color4f color : new Color4f[]{null, TINT}) {
                int[] expected = guarded(stride * height);
                int[] actual = expected.clone();
                convolution.weighted(source, WIDTH, HEIGHT, STRIDE, actual, width, height, stride,
                        -3, 2, horizontal, weights, 5, color);
                assertEquals(0, weights.position());
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int pixel = 0;
                        for (int shift = 0; shift < 32; shift += 8) {
                            float value = 0;
                            for (int k = -2; k <= 2; k++) {
                                value += weights.get(k + 2) * sample(x - 3 + (horizontal ? k : 0),
                                        y + 2 + (horizontal ? 0 : k), color == null ? shift : 24);
                            }
                            if (color != null) {
                                value *= switch (shift) {
                                    case 0 -> 0.125f;
                                    case 8 -> 0.25f;
                                    default -> 0.5f;
                                };
                            }
                            pixel |= (int) value << shift;
                        }
                        expected[y * stride + x] = pixel;
                    }
                }
                assertArrayEquals(expected, actual);
            }
        }
    }

    private int sample(int x, int y, int shift) {
        return x < 0 || x >= WIDTH || y < 0 || y >= HEIGHT ? 0 : source[y * STRIDE + x] >>> shift & 255;
    }

    private static int[] guarded(int size) {
        int[] array = new int[size];
        Arrays.fill(array, GUARD);
        return array;
    }
}
