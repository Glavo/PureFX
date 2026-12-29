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

package test.robot.javafx.stage;

import com.sun.glass.ui.Application;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import test.robot.testharness.RobotCapabilities;
import test.robot.testharness.VisualTestBase;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

@RobotCapabilities.Capture
@EnabledIfSystemProperty(named = "purefx.xdg.backend", matches = "x11")
public class X11TransparencyTest extends VisualTestBase {
    private boolean composited;
    private Rectangle tile;
    private Scene foreground;
    private Popup popup;

    @AfterEach
    public void hidePopup() {
        if (popup != null)
            runAndWait(popup::hide);
    }

    @Test
    public void compositesStageAndPopupOverOpaqueWindow() {
        runAndWait(() -> {
            composited = Platform.isSupported(ConditionalFeature.TRANSPARENT_WINDOW);
            assumeTrue(composited || Application.GetApplication().shouldUpdateWindow(),
                    "Requires an X11 compositor or SHAPE");
            var background = getStage();
            background.setScene(new Scene(new Group(), 400, 300, Color.BLUE));
            background.show();

            var stage = getStage();
            stage.initStyle(StageStyle.TRANSPARENT);
            stage.initOwner(background);
            stage.setX(background.getX() + 40);
            stage.setY(background.getY() + 40);
            tile = new Rectangle(40, 40, 80, 80);
            tile.setFill(Color.rgb(255, 0, 0, 0.75));
            foreground = new Scene(new Group(tile), 320, 220, Color.TRANSPARENT);
            stage.setScene(foreground);
            stage.show();

            popup = new Popup();
            var center = new Rectangle(30, 30, 60, 60);
            center.setFill(Color.LIME);
            popup.getContent().addAll(new Rectangle(120, 120, Color.TRANSPARENT), center);
            popup.show(stage, stage.getX() + 160, stage.getY() + 40);
        });
        waitFirstFrame();
        runAndWait(() -> {
            assertColorEquals(Color.BLUE, getColor(foreground, 20, 20), 0.02);
            var expected = composited ? Color.color(0.75, 0, 0.25) : Color.RED;
            assertColorEquals(expected, getColor(foreground, 80, 80), 0.02);
            assertColorEquals(Color.BLUE, getColor(popup.getScene(), 15, 15), 0.02);
            assertColorEquals(Color.LIME, getColor(popup.getScene(), 60, 60), 0.02);
            tile.setFill(Color.RED);
            tile.setY(130);
        });
        // A shape change can also require a separate Expose and repaint of the window underneath.
        var samples = new Color[2];
        for (int i = 0; i < 10; i++) {
            waitNextFrame();
            runAndWait(() -> {
                samples[0] = getColor(foreground, 80, 80);
                samples[1] = getColor(foreground, 80, 160);
            });
            if (testColorEquals(Color.BLUE, samples[0], 0.02) && testColorEquals(Color.RED, samples[1], 0.02))
                break;
        }
        assertColorEquals(Color.BLUE, samples[0], 0.02);
        assertColorEquals(Color.RED, samples[1], 0.02);
    }
}
