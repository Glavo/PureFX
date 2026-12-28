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

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.glavo.purefx.internal.glass.PureGlassWindow;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/// Interactive by default. The automated mode never changes the system clipboard.
public final class DesktopGallery {
    public static void main(String[] args) throws Exception {
        boolean verify = java.util.Arrays.asList(args).contains("--verify");
        var done = new CompletableFuture<Void>();
        Thread.setDefaultUncaughtExceptionHandler((_, error) -> {
            error.printStackTrace();
            done.completeExceptionally(error);
        });
        Platform.startup(() -> Platform.runLater(() -> {
            try {
                show(done, verify);
            } catch (Throwable error) {
                done.completeExceptionally(error);
            }
        }));
        try {
            if (verify)
                done.get(30, TimeUnit.SECONDS);
            else
                done.get();
        } finally {
            Platform.exit();
        }
    }

    private static void show(CompletableFuture<Void> done, boolean verify) {
        Platform.setImplicitExit(false);
        var stage = new Stage();
        long eventThread = Thread.currentThread().threadId();
        var input = new TextField();
        input.setPromptText("Type here to test IME");
        var status = new Label();
        var table = new TableView<String>();
        var column = new TableColumn<String, String>("Drag a row into the editor");
        column.setCellValueFactory(item -> new javafx.beans.property.ReadOnlyStringWrapper(item.getValue()));
        column.setPrefWidth(320);
        table.getColumns().add(column);
        for (int i = 1; i <= 200; i++)
            table.getItems().add("Example " + i);
        table.setOnDragDetected(event -> {
            String value = table.getSelectionModel().getSelectedItem();
            if (value == null)
                return;
            var board = table.startDragAndDrop(TransferMode.COPY);
            board.setContent(content(value));
            event.consume();
        });
        input.setOnDragOver(event -> {
            if (event.getDragboard().hasString())
                event.acceptTransferModes(TransferMode.COPY);
            event.consume();
        });
        input.setOnDragDropped(event -> {
            boolean text = event.getDragboard().hasString();
            if (text)
                input.setText(event.getDragboard().getString());
            event.setDropCompleted(text);
            event.consume();
        });
        var copy = new Button("Copy");
        copy.setOnAction(_ -> Clipboard.getSystemClipboard().setContent(content(input.getText())));
        var paste = new Button("Paste");
        paste.setOnAction(_ -> input.setText(Clipboard.getSystemClipboard().getString()));
        var choose = new Button("Open file");
        choose.setOnAction(_ -> {
            var file = new FileChooser().showOpenDialog(stage);
            if (file != null)
                input.setText(file.toString());
        });
        var modal = new Button("Dialog");
        modal.setOnAction(_ -> {
            var dialog = new Alert(Alert.AlertType.INFORMATION, "Nested event loop", ButtonType.OK);
            dialog.initOwner(stage);
            dialog.showAndWait();
        });
        var menu = new ComboBox<String>();
        menu.getItems().addAll("Mercury", "Venus", "Earth");
        menu.getSelectionModel().selectFirst();
        var canvas = new Canvas(320, 66);
        var animate = new CheckBox("Animate");
        var speed = new Slider(0.5, 5, 2);
        var animation = new AnimationTimer() {
            @Override
            public void handle(long now) {
                var g = canvas.getGraphicsContext2D();
                g.setFill(Color.ALICEBLUE);
                g.fillRect(0, 0, 320, 66);
                g.setFill(Color.CORNFLOWERBLUE);
                g.fillOval(140 + 132 * Math.sin(now * 1e-9 * speed.getValue()), 12, 42, 42);
            }
        };
        animate.selectedProperty().addListener((_, _, active) -> {
            if (active)
                animation.start();
            else
                animation.stop();
        });
        animate.setSelected(true);
        var buttons = new HBox(8, copy, paste, choose, modal, menu);
        var body = new VBox(10, input, buttons, table, new HBox(10, canvas, new VBox(8, animate, speed)), status);
        body.setStyle("-fx-padding: 16; -fx-background-color: #244268;");
        status.setTextFill(Color.WHITE);
        VBox.setVgrow(table, Priority.ALWAYS);
        stage.setScene(new Scene(body, 560, 430));
        stage.setTitle("PureFX Desktop");
        stage.setOnHidden(_ -> {
            animation.stop();
            done.complete(null);
        });
        stage.outputScaleXProperty().addListener(_ -> status.setText("Scale " + stage.getOutputScaleX()));
        if (verify)
            stage.setAlwaysOnTop(true);
        stage.show();
        var window = (PureGlassWindow) com.sun.glass.ui.Window.getWindows().getFirst();
        var handles = window.nativeSurface();
        if (handles == null || handles.nativeHandle() == 0)
            throw new AssertionError("Missing native surface");
        String description = handles.nativeSurfaceKind() + " / " + javafx.stage.Screen.getScreens().size()
                + " screens / scale " + stage.getOutputScaleX();
        status.setText(description);
        System.out.println(description);
        if (!verify)
            return;

        var wait = new javafx.animation.PauseTransition(Duration.millis(900));
        wait.setOnFinished(_ -> Platform.runLater(() -> {
            if (stage.getScene().getWidth() < 500 || stage.getScene().getHeight() < 350)
                throw new AssertionError(
                        "Incorrect client size " + stage.getScene().getWidth() + "x" + stage.getScene().getHeight());
            if (handles.nativeSurfaceKind().name().equals("WIN32_HWND")) {
                var point = body.localToScreen(5, 5);
                var color = new Robot().getPixelColor(point.getX(), point.getY());
                if (!Color.web("#244268").equals(color))
                    throw new AssertionError("Unexpected window pixel " + color + " at " + point + " for window "
                            + stage.getX() + ", " + stage.getY());
            }
            stage.setAlwaysOnTop(false);
            menu.show();
            if (!menu.isShowing() || com.sun.glass.ui.Window.getWindows().stream().noneMatch(
                    w -> w.isPopup() && ((PureGlassWindow) w).nativeSurface().nativeHandle() != 0))
                throw new AssertionError("Missing native popup");
            menu.hide();
            var dialog = new Stage();
            dialog.initOwner(stage);
            dialog.setScene(new Scene(new StackPane(new Label("Modal window")), 240, 100));
            Platform.runLater(dialog::hide);
            dialog.showAndWait();
            if (dialog.isShowing())
                throw new AssertionError("Nested loop did not close");
            animate.setSelected(false);
            stage.setWidth(stage.getWidth() + 32);
            copy.requestFocus();
            System.out.println("Verified desktop presentation, popup and modal loop");
            if (ModuleLayer.boot().findModule("java.management").isPresent()) {
                Thread.ofPlatform().daemon().name("Glass idle probe").start(() -> measureIdle(stage, eventThread));
            } else
                Platform.runLater(stage::hide);
        }));
        wait.play();
    }

    private static void measureIdle(Stage stage, long eventThread) {
        try {
            var bean = java.lang.management.ManagementFactory.getThreadMXBean();
            if (bean.isThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled()) {
                Thread.sleep(1000);
                long start = System.nanoTime();
                long cpu = bean.getThreadCpuTime(eventThread);
                Thread.sleep(3000);
                long elapsed = bean.getThreadCpuTime(eventThread) - cpu;
                if (cpu < 0 || elapsed < 0)
                    throw new AssertionError("Glass event thread exited early");
                System.out.printf(java.util.Locale.ROOT, "Idle Glass event thread: %.3f ms CPU in %.3f s%n",
                        elapsed / 1e6, (System.nanoTime() - start) / 1e9);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        Platform.runLater(stage::hide);
    }

    private static ClipboardContent content(String value) {
        var data = new ClipboardContent();
        data.putString(value);
        return data;
    }
}
