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

package test.javafx.stage;

import com.sun.glass.ui.Window;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import test.util.Util;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "purefx.xdg.backend", matches = "wayland")
class WaylandWindowTest {
    @Test
    void preservesTransparentStageAndPopup() {
        var started = new CountDownLatch(1);
        Util.startup(started, started::countDown);
        try {
            Util.runAndWait(() -> {
                assertTrue(Platform.isSupported(ConditionalFeature.TRANSPARENT_WINDOW));
                var stage = new Stage(StageStyle.TRANSPARENT);
                stage.setScene(new Scene(new Group(new Rectangle(40, 40)), 160, 120, Color.TRANSPARENT));
                stage.show();
                var popup = new Popup();
                popup.getContent().add(new Rectangle(20, 20));
                popup.show(stage, 20, 20);

                var windows = Window.getWindowsClone();
                assertEquals(2, windows.size());
                assertTrue(windows.stream().anyMatch(Window::isPopup));
                assertTrue(windows.stream().allMatch(Window::isTransparentWindow));
            });
        } finally {
            Util.shutdown();
        }
    }
}
