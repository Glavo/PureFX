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

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import javafx.util.Duration;
import netscape.javascript.JSObject;

/// Opt-in desktop verification using an inline document only.
public final class WebSmoke {
    private static final CompletableFuture<Void> result = new CompletableFuture<>();

    public static void main(String[] args) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> {
            failure.printStackTrace();
            result.completeExceptionally(failure);
        });
        Platform.startup(() -> {
            try {
                Stage stage = new Stage();
                WebView view = new WebView();
                var engine = view.getEngine();
                engine.setConfirmHandler(question -> "confirm".equals(question));
                engine.setPromptHandler(prompt -> "answer");
                var overlay = new Rectangle(32, 32, Color.BLUE);
                var clip = new Rectangle(320, 240);
                clip.setArcWidth(60);
                clip.setArcHeight(60);
                view.setClip(clip);
                var root = new StackPane(view, overlay);
                root.setMaxSize(320, 240);
                stage.setScene(new Scene(new StackPane(root), 320, 240));
                stage.setTitle("PureFX Web smoke");
                engine.setOnError(e -> result.completeExceptionally(e.getException()));
                engine.getLoadWorker().stateProperty().addListener((obs, old, state) -> {
                    System.out.println("Navigation " + state + " " + engine.getTitle());
                    if (state != Worker.State.SUCCEEDED) return;
                    var delay = new PauseTransition(Duration.seconds(2));
                    delay.setOnFinished(e -> Platform.runLater(() -> {
                        try {
                            if (!"PureFX".equals(engine.executeScript("document.title"))) throw new AssertionError("Title");
                            if (!Integer.valueOf(42).equals(engine.executeScript("6*7"))) throw new AssertionError("Number");
                            var obj = (JSObject) engine.executeScript("({a: 1})");
                            obj.setMember("a", "Hello");
                            if (!"Hello".equals(obj.getMember("a"))) throw new AssertionError("JSObject");
                            if (Boolean.getBoolean("purefx.test.dialogs")) {
                                if (!Boolean.TRUE.equals(engine.executeScript("confirm('confirm')"))) throw new AssertionError("Confirm");
                                if (!"answer".equals(engine.executeScript("prompt('prompt')"))) throw new AssertionError("Prompt");
                            }
                            if (Boolean.getBoolean("purefx.test.osr")) {
                                var pixels = root.snapshot(null, null).getPixelReader();
                                System.out.printf("OSR center=%08x body=%08x corner=%08x%n", pixels.getArgb(160, 120),
                                        pixels.getArgb(60, 60), pixels.getArgb(0, 0));
                                if (pixels.getArgb(160, 120) != 0xff0000ff || pixels.getArgb(60, 60) != 0xffff0000
                                        || pixels.getArgb(0, 0) == 0xffff0000) throw new AssertionError("Composition");
                            }
                            stage.hide();
                            result.complete(null);
                        } catch (Throwable error) { result.completeExceptionally(error); }
                    }));
                    delay.play();
                });
                engine.loadContent("<html><title>PureFX</title><body style='background:red'></body></html>");
                stage.show();
            } catch (Throwable error) { result.completeExceptionally(error); }
        });
        try { result.get(25, TimeUnit.SECONDS); }
        finally { Platform.exit(); }
        System.out.println("Web smoke passed");
    }
}
