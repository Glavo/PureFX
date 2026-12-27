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

import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import test.robot.testharness.RobotCapabilities;
import test.robot.testharness.VisualTestBase;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.WINDOWS)
public class PopupWindowTest extends VisualTestBase {
    private Stage stage;
    private Rectangle owner;
    private Popup popup;
    private Button button;
    private int actions;
    private int clicks;
    private int autoHides;

    @BeforeEach
    void setup() {
        runAndWait(() -> {
            stage = getStage();
            owner = new Rectangle(20, 20, Color.BLACK);
            stage.setScene(new Scene(new Group(owner), 320, 200, Color.BLUE));
            stage.show();

            button = new Button("Select");
            button.setOnAction(e -> actions++);
            button.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    clicks++;
                }
            });
            popup = new Popup();
            popup.setAutoFix(false);
            popup.setAutoHide(true);
            popup.setConsumeAutoHidingEvents(false);
            popup.setOnAutoHide(e -> autoHides++);
            popup.getContent().add(new HBox(
                    new Rectangle(40, 60, Color.TRANSPARENT),
                    new Rectangle(40, 60, Color.color(1, 0, 0, 0.5)),
                    new Rectangle(40, 60, Color.LIME), button));
        });
        waitFirstFrame();
        showPopup();
    }

    private void showPopup() {
        runAndWait(() -> popup.show(owner, stage.getX() + 40, stage.getY() + 40));
        waitNextFrame();
    }

    @Test
    @RobotCapabilities.Capture
    void compositesOverOwner() {
        runAndWait(() -> {
            Scene scene = popup.getScene();
            assertColorEquals(Color.BLUE, getColor(scene, 20, 30), 0.04);
            assertColorEquals(Color.PURPLE, getColor(scene, 60, 30), 0.04);
            assertColorEquals(Color.LIME, getColor(scene, 100, 30), 0.04);
        });
    }

    @Test
    @RobotCapabilities.Input
    void deliversButtonClick() {
        runAndWait(() -> {
            assertTrue(stage.isFocused());
            getRobot().mouseMove(button.localToScreen(button.getWidth() / 2, button.getHeight() / 2));
            getRobot().mousePress(MouseButton.PRIMARY);
        });
        try {
            waitNextFrame();
            runAndWait(() -> {
                assertTrue(stage.isFocused(), "Pressing the popup must not deactivate its owner");
                assertTrue(button.isArmed());
            });
        } finally {
            runAndWait(() -> getRobot().mouseRelease(MouseButton.PRIMARY));
        }
        waitNextFrame();
        runAndWait(() -> {
            assertTrue(popup.isShowing());
            assertEquals(0, autoHides);
            assertEquals(1, actions);
            assertEquals(1, clicks);
        });
    }

    @Test
    @RobotCapabilities.Input
    void autoHidesOnOutsidePress() {
        for (int i = 0; i < 2; i++) {
            if (i > 0) {
                showPopup();
            }
            runAndWait(() -> {
                getRobot().mouseMove(stage.getX() + 40, stage.getY() + 160);
                getRobot().mousePress(MouseButton.PRIMARY);
            });
            try {
                waitNextFrame();
                runAndWait(() -> assertFalse(popup.isShowing()));
            } finally {
                runAndWait(() -> getRobot().mouseRelease(MouseButton.PRIMARY));
            }
        }
        assertEquals(2, autoHides);
    }
}
