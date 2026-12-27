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

import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HeaderBar;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import test.util.Util;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ExtendedHeaderBarTest {
    @BeforeAll
    static void start() {
        var ready = new CountDownLatch(1);
        Util.startup(ready, ready::countDown);
    }

    @AfterAll
    static void stop() {
        Util.shutdown();
    }

    @Test
    void customTitleFillsHeaderBeforeAndAfterTogglingSystemButtons() {
        Util.runAndWait(() -> {
            assumeTrue(Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW));
            var stage = new Stage(StageStyle.EXTENDED);
            HeaderBar.setSystemButtonHeight(stage, 0);
            var title = new BorderPane();
            title.setPrefHeight(40);
            var header = new HeaderBar(null, title, null);
            var frame = new BorderPane();
            frame.setTop(header);
            stage.setScene(new Scene(frame, 800, 490));
            stage.show();

            checkCustomTitle(stage, frame, header, title);
            HeaderBar.setSystemButtonHeight(stage, HeaderBar.USE_DEFAULT_SIZE);
            frame.layout();
            double reserved = HeaderBar.getLeftSystemInset(stage).getWidth()
                    + HeaderBar.getRightSystemInset(stage).getWidth();
            if (System.getProperty("os.name").startsWith("Windows")) {
                assertTrue(reserved > 0);
            }
            assertEquals(header.getWidth() - reserved, title.getWidth(), 1.0);

            HeaderBar.setSystemButtonHeight(stage, 0);
            checkCustomTitle(stage, frame, header, title);
        });
    }

    private static void checkCustomTitle(Stage stage, BorderPane frame, HeaderBar header, BorderPane title) {
        frame.layout();
        assertEquals(0, HeaderBar.getLeftSystemInset(stage).getWidth());
        assertEquals(0, HeaderBar.getRightSystemInset(stage).getWidth());
        assertEquals(0, HeaderBar.getSystemMinHeight(stage));
        assertTrue(header.getWidth() > 0);
        assertEquals(header.getWidth(), title.getWidth(), 0.01);
    }
}
