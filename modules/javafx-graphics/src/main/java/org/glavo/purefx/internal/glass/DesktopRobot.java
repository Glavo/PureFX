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

package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.Application;
import com.sun.glass.ui.GlassRobot;
import com.sun.glass.ui.Screen;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.paint.Color;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.capture.CapturedFrame;
import org.glavo.purefx.internal.glass.spi.capture.ScreenCaptureCapability;
import org.glavo.purefx.internal.glass.spi.host.DisplayTopologyCapability;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

final class DesktopRobot extends GlassRobot {
    private final DesktopApplication app;
    private final ScreenCaptureCapability capture;
    private final DisplayTopologyCapability topology;
    private DesktopRobotInput input;

    DesktopRobot(DesktopApplication app) {
        this.app = app;
        capture = app.host().queryCapability(ScreenCaptureCapability.class);
        topology = app.host().queryCapability(DisplayTopologyCapability.class);
    }

    @Override
    public void create() {
        Application.checkEventThread();
        input = app.host().queryCapability(DesktopRobotInput.class);
    }

    @Override
    public void destroy() {
        input = null;
    }

    private DesktopRobotInput input() {
        Application.checkEventThread();
        if (input == null)
            throw new UnsupportedOperationException("The desktop does not support synthetic input");
        return input;
    }

    @Override
    public void keyPress(KeyCode key) {
        input().key(key, true);
    }

    @Override
    public void keyRelease(KeyCode key) {
        input().key(key, false);
    }

    @Override
    public double getMouseX() {
        return input().x();
    }

    @Override
    public double getMouseY() {
        return input().y();
    }

    @Override
    public void mouseMove(double x, double y) {
        input().move(x, y);
    }

    @Override
    public void mouseWheel(int amount) {
        input().wheel(amount);
    }

    @Override
    public void mousePress(MouseButton... buttons) {
        for (var button : buttons)
            input().button(button, true);
    }

    @Override
    public void mouseRelease(MouseButton... buttons) {
        for (var button : buttons)
            input().button(button, false);
    }

    @Override
    public Color getPixelColor(double x, double y) {
        Application.checkEventThread();
        if (topology == null || capture == null)
            return Color.TRANSPARENT;
        for (var display : topology.displays()) {
            if (!display.logicalBounds().contains((float) x, (float) y))
                continue;
            float pixel = 1 / display.scaleFactor();
            var region = new Rect((float) x, (float) y, pixel, pixel);
            try (var frame = app.await(capture.captureRegion(region))) {
                if (frame != null)
                    return convertFromIntArgb(pixel(frame, 0, 0));
            }
        }
        return Color.TRANSPARENT;
    }

    @Override
    public void getScreenCapture(int x, int y, int width, int height, int[] data, boolean scaleToFit) {
        Application.checkEventThread();
        if (capture == null || topology == null)
            throw new UnsupportedOperationException("No screen capture service");
        var primary = Screen.getMainScreen();
        float sx = primary.getRecommendedOutputScaleX(), sy = primary.getRecommendedOutputScaleY();
        var area = new Rect(x / sx, y / sy, width / sx, height / sy).intersect(topology.virtualDesktopLogicalBounds());
        java.util.Arrays.fill(data, 0);
        if (area.isEmpty())
            return;
        try (var frame = app.await(capture.captureRegion(area))) {
            if (frame == null)
                return;
            int left = Math.max(0, Math.round(area.x() * sx) - x);
            int top = Math.max(0, Math.round(area.y() * sy) - y);
            int w = Math.min(width - left, Math.round(area.width() * sx));
            int h = Math.min(height - top, Math.round(area.height() * sy));
            for (int row = 0; row < h; row++) {
                int py = (int) ((long) row * frame.height() / h);
                for (int col = 0; col < w; col++) {
                    int px = (int) ((long) col * frame.width() / w);
                    data[(row + top) * width + col + left] = pixel(frame, px, py);
                }
            }
        }
    }

    private static final ValueLayout.OfInt PIXEL = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private static int pixel(CapturedFrame frame, int x, int y) {
        int argb = frame.pixels().get(PIXEL, (long) y * frame.strideBytes() + 4L * x);
        return frame.bgraOrder() ? argb : (argb & 0xff00ff00) | ((argb >>> 16) & 255) | ((argb & 255) << 16);
    }
}
