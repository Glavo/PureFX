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

import javafx.application.Application;
import javafx.application.Platform;
import javafx.animation.AnimationTimer;
import javafx.scene.Group;
import javafx.scene.paint.Color;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class SnapshotProbe {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createDirectories(Path.of(args[0]));
        boolean linked = args.length > 1 && args[1].equals("--jlink");
        if (linked && (ModuleLayer.boot().findModule("java.desktop").isPresent()
                || !Scene.class.getModule().isNamed())) {
            throw new AssertionError("Expected linked JavaFX modules without java.desktop");
        }

        var done = new CompletableFuture<Void>();
        Platform.startup(() -> Platform.runLater(() -> {
            try {
                if (!linked) {
                    checkBackend();
                }
                Application.setUserAgentStylesheet(Application.STYLESHEET_MODENA);
                var controls = SnapshotScenes.controls();
                var image = capture(directory, "modena", controls);
                SnapshotScenes.checkControls(controls, image);
                capture(directory, "tiles", SnapshotScenes.tiles());
                GPUProbe.check3D(directory, javafx.scene.SceneAntialiasing.DISABLED);
                checkUpload(done);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        }));
        try {
            done.get(60, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
    }

    // Sample the Glass framebuffer after an asynchronous upload, including an off-screen edge.
    private static void checkUpload(CompletableFuture<Void> done) {
        Platform.setImplicitExit(false);
        var stage = new Stage(StageStyle.UNDECORATED);
        var scene = new Scene(new Group(), 128, 96, Color.CORNFLOWERBLUE);
        stage.setScene(scene);
        stage.setX(940);
        stage.setY(40);
        stage.show();
        var robot = new Robot();
        new AnimationTimer() {
            final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);

            @Override
            public void handle(long now) {
                try {
                    Color pixel = robot.getPixelColor(stage.getX() + 12, stage.getY() + 12);
                    if (!Color.CORNFLOWERBLUE.equals(pixel)) {
                        if (System.nanoTime() < deadline)
                            return;
                        throw new AssertionError("Headless upload returned " + pixel);
                    }
                    stop();
                    stage.hide();
                    done.complete(null);
                } catch (Throwable error) {
                    stop();
                    done.completeExceptionally(error);
                }
            }
        }.start();
    }

    // The linked runtime intentionally exports only public APIs to this probe.
    private static void checkBackend() {
        var toolkit = com.sun.javafx.tk.Toolkit.getToolkit();
        var glass = com.sun.glass.ui.Application.GetApplication();
        var pipeline = com.sun.prism.GraphicsPipeline.getPipeline();
        if (!(toolkit instanceof com.sun.javafx.tk.quantum.QuantumToolkit)
                || !(glass instanceof com.sun.glass.ui.headless.HeadlessApplication)
                || !(pipeline instanceof org.glavo.purefx.internal.prism.sw.SWPipeline)
                || pipeline.isHardwareAccelerated() || !"sw".equals(pipeline.getBackendName())
                || !pipeline.getClass().getName().endsWith(".SWPipeline")) {
            throw new AssertionError("Unexpected rendering backend: " + toolkit + ", " + glass + ", " + pipeline);
        }
        int lanes = org.glavo.purefx.internal.prism.sw.PureRasterWorkers.lanes();
        if (lanes != Integer.getInteger("purefx.sw.threads", 0)) {
            throw new AssertionError("Unexpected raster lane count: " + lanes);
        }
    }

    private static Image capture(Path directory, String name, Scene scene) throws IOException {
        var image = scene.snapshot(null);
        byte[] raw = pixels(image);
        Files.write(directory.resolve(name + ".bgra"), raw);
        Path png = directory.resolve(name + ".png");
        SnapshotPNG.write(png, image);
        try (var input = Files.newInputStream(png)) {
            var decoded = new Image(input);
            if (decoded.isError() || decoded.getWidth() != image.getWidth()
                    || decoded.getHeight() != image.getHeight()) {
                throw new AssertionError("Cannot reload " + png, decoded.getException());
            }
            int index = Arrays.mismatch(raw, pixels(decoded));
            if (index >= 0) {
                throw new AssertionError(png + " changed pixel data at byte " + index);
            }
        }
        return image;
    }

    private static byte[] pixels(Image image) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        byte[] bgra = new byte[width * height * 4];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getByteBgraPreInstance(), bgra, 0, width * 4);
        return bgra;
    }
}
