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
import javafx.scene.*;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.effect.BlendMode;
import javafx.scene.effect.DropShadow;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.effect.Light;
import javafx.scene.effect.Lighting;
import javafx.scene.layout.Pane;
import javafx.scene.paint.*;
import javafx.scene.shape.Box;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Rotate;
import javafx.stage.Modality;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.FileChooser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;

public final class WebPlatformProbe {
    private WebPlatformProbe() {}

    public static void main(String[] args) {
        Platform.startup(WebPlatformProbe::start);
    }

    private static void start() {
        if (System.getProperty("purefx.web.bound.url", "").isEmpty())
            throw new AssertionError("Endpoint not published before startup");
        Stage stage = new Stage();
        var root = new Pane();
        var text = new TextField();
        text.setPromptText("Type here");
        text.resizeRelocate(24, 24, 220, 36);
        text.setPrefSize(220, 36);
        text.textProperty().addListener((_, _, value) -> stage.setTitle("Input " + value));
        var open = new Button("Dialog");
        open.relocate(270, 24);
        open.setPrefSize(110, 36);
        open.setOnAction(_ -> {
            Stage dialog = new Stage();
            dialog.initOwner(stage);
            dialog.initModality(Modality.APPLICATION_MODAL);
            dialog.setTitle("Modal");
            var close = new Button("Close");
            close.setOnAction(_ -> dialog.close());
            dialog.setScene(new Scene(new javafx.scene.layout.StackPane(close), 240, 100));
            dialog.showAndWait();
            // Applications may restore a saved desktop position after showing a window.
            stage.setX(350);
            stage.setY(150);
            stage.sizeToScene();
            if (stage.getScene().getWidth() != stage.getWidth() || stage.getScene().getHeight() != stage.getHeight())
                throw new AssertionError("The primary scene must fill the browser viewport after sizeToScene");
            stage.setTitle("Returned");
        });
        var select = new Button("Select");
        select.relocate(640, 100);
        select.setPrefSize(90, 36);
        select.setOnAction(_ -> {
            var anchor = select.localToScreen(0, select.getHeight());
            var popup = new Popup();
            popup.setAutoFix(false);
            var option = new Button("Choose");
            option.setPrefSize(90, 36);
            option.setOnAction(event -> {
                popup.hide();
                stage.setTitle("Selected");
            });
            popup.getContent().add(option);
            popup.show(select, anchor.getX(), anchor.getY());
        });
        var label = new Label("PureFX   \u6d4b\u8bd5\u6587\u672c   \u65e5\u672c\u8a9e");
        label.relocate(24, 76);
        label.setStyle("-fx-font-size: 22px");
        var gradient = new Rectangle(24, 125, 220, 120);
        gradient.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.RED), new Stop(1, Color.BLUE)));
        gradient.setEffect(new DropShadow(12, 4, 5, Color.BLACK));
        var canvas = new Canvas(110, 120);
        canvas.relocate(270, 125);
        canvas.getGraphicsContext2D().setFill(Color.LIME);
        canvas.getGraphicsContext2D().fillRect(0, 0, 110, 120);
        var box = new Box(80, 80, 80);
        box.setMaterial(new PhongMaterial(Color.ORANGE));
        box.setRotationAxis(Rotate.Y_AXIS);
        box.setRotate(24);
        box.setTranslateX(90);
        box.setTranslateY(85);
        var scene = new SubScene(new Group(box, new AmbientLight(Color.WHITE)), 180, 170, true,
                SceneAntialiasing.DISABLED);
        scene.setCamera(new PerspectiveCamera(false));
        scene.setFill(Color.WHITE);
        scene.relocate(400, 100);
        var snapshot = new Button("Snapshot");
        snapshot.relocate(400, 24);
        snapshot.setPrefSize(110, 36);
        snapshot.setOnAction(_ -> {
            var image = canvas.snapshot(null, null);
            if (image.getPixelReader().getColor(40, 40).getGreen() > 0.9)
                stage.setTitle("Snapshot OK");
        });
        var files = new Button("Open");
        files.relocate(530, 24);
        files.setPrefSize(90, 36);
        files.setOnAction(_ -> {
            var file = new FileChooser().showOpenDialog(stage);
            try {
                if (file != null && Files.readString(file.toPath()).equals("PureFX upload"))
                    stage.setTitle("Upload OK");
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        var save = new Button("Save");
        save.relocate(640, 24);
        save.setPrefSize(90, 36);
        save.setOnAction(_ -> {
            var chooser = new FileChooser();
            chooser.setInitialFileName("saved.txt");
            var file = chooser.showSaveDialog(stage);
            try {
                if (file != null)
                    Files.writeString(file.toPath(), "PureFX download");
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        var blur = new Rectangle(44, 44, Color.BLACK);
        blur.setEffect(new GaussianBlur(10));
        blur.relocate(32, 286);
        var top = new Rectangle(44, 44, Color.CYAN);
        top.setBlendMode(BlendMode.MULTIPLY);
        var blend = new Group(new Rectangle(44, 44, Color.YELLOW), top);
        blend.relocate(128, 286);
        var lit = new Rectangle(44, 44, Color.WHITE);
        var lighting = new Lighting(new Light.Distant(0, 90, Color.WHITE));
        lighting.setSurfaceScale(0);
        lighting.setDiffuseConstant(0.5);
        lighting.setSpecularConstant(0);
        lit.setEffect(lighting);
        lit.relocate(224, 286);
        var check = new CheckBox("Selected");
        check.setSelected(true);
        check.setCache(true);
        check.relocate(300, 300);
        root.getChildren().addAll(text, open, select, label, gradient, canvas, scene, snapshot, files, save, blur, blend, lit, check);
        stage.setScene(new Scene(root, 640, 360, Color.WHITE));
        stage.setTitle("PureFX test");
        stage.show();
    }
}
