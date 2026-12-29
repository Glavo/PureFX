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

package org.glavo.purefx.smoke;

import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.Pane;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.web.WebView;
import javafx.stage.Stage;

/// Exercises the browser integrations without native media devices or external pages.
public final class WebServicesProbe {
    private WebServicesProbe() {}

    public static void main(String[] args) {
        Platform.startup(() -> {
            var stage = new Stage();
            var view = new WebView();
            view.setPrefSize(320, 180);
            view.relocate(20, 90);
            var engine = view.getEngine();
            engine.setOnStatusChanged(event -> stage.setTitle(event.getData()));
            engine.getLoadWorker().stateProperty().addListener((_, _, state) -> {
                if (state == Worker.State.SUCCEEDED) {
                    Platform.runLater(() -> {
                        Object result = engine.executeScript("document.body.textContent.trim()");
                        if (!"Inline content".equals(result))
                            throw new AssertionError("Unexpected iframe content: " + result);
                        engine.executeScript("window.purefx.postMessage('status', document.title)");
                    });
                }
            });
            engine.loadContent("<!doctype html><title>Frame ready</title><body>Inline content</body>");

            var player = new MediaPlayer(new Media("synthetic://smoke?video=false&duration=0.4&freq=440"));
            player.setOnError(() -> { throw player.getError(); });
            var play = new Button("Play");
            play.relocate(20, 20);
            play.setPrefSize(100, 40);
            play.setOnAction(_ -> {
                view.relocate(60, 110);
                player.play();
            });

            stage.setScene(new Scene(new Pane(view, play), 800, 500));
            stage.show();
        });
    }
}
