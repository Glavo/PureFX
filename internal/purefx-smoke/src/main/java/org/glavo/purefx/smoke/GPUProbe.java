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

import com.sun.prism.GraphicsPipeline;
import com.sun.prism.impl.PrismSettings;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.canvas.Canvas;
import javafx.scene.effect.*;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.*;
import javafx.scene.shape.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontSmoothingType;
import javafx.scene.text.Text;
import javafx.scene.transform.Rotate;
import org.glavo.purefx.internal.prism.gpu.PureGPUPipeline;
import org.glavo.purefx.internal.prism.sw.SWPipeline;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class GPUProbe {
    public static void main(String[] args) throws Exception {
        var directory = Files.createDirectories(Path.of(args[0]));
        var reference = args.length > 1 ? Path.of(args[1]) : null;
        var done = new CompletableFuture<Void>();
        Platform.startup(() -> Platform.runLater(() -> {
            try {
                var pipeline = GraphicsPipeline.getPipeline();
                if (reference == null ? !(pipeline instanceof SWPipeline) : !(pipeline instanceof PureGPUPipeline)) {
                    throw new AssertionError("Unexpected pipeline " + pipeline);
                }
                String expected = reference == null ? "sw" : PrismSettings.tryOrder.getFirst();
                if (pipeline.isHardwareAccelerated() != (reference != null)
                        || !pipeline.getBackendName().equals(expected)) {
                    throw new AssertionError("Unexpected backend " + pipeline.getBackendName());
                }
                var controls = SnapshotScenes.controls();
                capture(directory, reference, "modena", controls);
                capture(directory, reference, "tiles", SnapshotScenes.tiles());
                capture(directory, reference, "paint", paint());
                capture(directory, reference, "effects", effects());
                if (pipeline.is3DSupported()) {
                    check3D(directory, SceneAntialiasing.DISABLED);
                    if (pipeline.isMSAASupported())
                        check3D(directory, SceneAntialiasing.BALANCED);
                }
                done.complete(null);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        }));
        try {
            done.get(75, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
    }

    private static void capture(Path directory, Path reference, String name, Scene scene) throws IOException {
        var image = scene.snapshot(null);
        SnapshotPNG.write(directory.resolve(name + ".png"), image);
        int w = (int) image.getWidth(), h = (int) image.getHeight();
        byte[] pixels = new byte[w * h * 4];
        image.getPixelReader().getPixels(0, 0, w, h, PixelFormat.getByteBgraPreInstance(), pixels, 0, w * 4);
        Files.write(directory.resolve(name + ".bgra"), pixels);
        if (reference == null)
            return;
        byte[] expected = Files.readAllBytes(reference.resolve(name + ".bgra"));
        if (expected.length != pixels.length)
            throw new AssertionError("Different snapshot dimensions");
        long total = 0, different = 0;
        for (int i = 0; i < pixels.length; i += 4) {
            int max = 0;
            for (int channel = i; channel < i + 4; channel++) {
                int error = Math.abs((expected[channel] & 255) - (pixels[channel] & 255));
                max = Math.max(max, error);
                total += error;
            }
            if (max > 16)
                different++;
        }
        double mean = (double) total / pixels.length;
        double fraction = (double) different / (w * h);
        System.out.printf(Locale.ROOT, "%s mean channel error %.4f, pixels over 16: %.4f%%%n", name, mean,
                fraction * 100);
        if (name.equals("tiles") ? total != 0 : mean > 1 || fraction > 0.015) {
            throw new AssertionError("Unexpected rendering difference for " + name);
        }
    }

    private static Scene effects() {
        var root = new Group();
        int index = 0;
        for (var mode : BlendMode.values()) {
            var backdrop = new Rectangle(32, 32, Color.ROYALBLUE);
            var top = new Rectangle(32, 32, Color.SALMON);
            top.setOpacity(0.6);
            top.setBlendMode(mode);
            var group = new Group(backdrop, top);
            group.relocate(index % 8 * 64 + 16, index / 8 * 64 + 16);
            root.getChildren().add(group);
            index++;
        }
        var map = new FloatMap(4, 4);
        map.setSamples(1, 1, 0.13f, -0.21f);
        for (Effect effect : new Effect[] {
            new Bloom(0.25), new BoxBlur(4, 6, 2), new ColorAdjust(0.28, 0.45, 0.22, 0.1),
            new DisplacementMap(map), new Glow(0.35), new InnerShadow(6, Color.BLUE),
            new Lighting(new Light.Point(30, 30, 20, Color.WHITE)),
            new Lighting(new Light.Spot(30, 30, 20, 1, Color.WHITE)), new MotionBlur(40, 8),
            new PerspectiveTransform(0, 0, 32, 3, 28, 30, 0, 32), new Reflection(0, 0.3, 0.6, 0),
            new SepiaTone(0.86), new Shadow(5, Color.DARKORANGE)
        }) {
            var source = new Rectangle(32, 32, Color.SALMON);
            source.setEffect(effect);
            var group = new Group(source);
            group.setTranslateX(index % 8 * 64 + 16);
            group.setTranslateY(index / 8 * 64 + 16);
            root.getChildren().add(group);
            index++;
        }
        return new Scene(root, 512, 64 * ((index + 7) / 8), Color.WHITESMOKE);
    }

    private static Scene paint() {
        var linear = new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.CORNFLOWERBLUE), new Stop(0.66, Color.CORAL), new Stop(1, Color.GOLD));
        var canvas = new Canvas(512, 256);
        var graphics = canvas.getGraphicsContext2D();
        graphics.setFill(linear);
        graphics.fillRoundRect(12, 14, 240, 96, 28, 28);
        graphics.setFill(Color.CADETBLUE);
        graphics.setGlobalBlendMode(BlendMode.MULTIPLY);
        graphics.fillOval(160, 30, 145, 110);
        var circle = new Circle(390, 76, 60, new RadialGradient(0, 0, 0.5, 0.5, 0.5, true,
                CycleMethod.NO_CYCLE, new Stop(0, Color.PINK), new Stop(1, Color.PURPLE)));
        circle.setClip(new Rectangle(352, 0, 100, 114));
        var lit = new Rectangle(310, 156, 172, 65);
        lit.setFill(Color.LIGHTBLUE);
        lit.setEffect(new Lighting(new Light.Distant(45, 60, Color.WHITE)));
        var text = new Text(18, 205, "PureFX \u4e2d\u6587  LCD");
        text.setFont(Font.font(24));
        text.setFontSmoothingType(FontSmoothingType.LCD);
        return new Scene(new Group(canvas, circle, lit, text), 512, 256, Color.WHITE);
    }

    private static Image solid(Color color) {
        var texture = new WritableImage(2, 2);
        for (int i = 0; i < 4; i++)
            texture.getPixelWriter().setColor(i & 1, i >> 1, color);
        return texture;
    }

    static void check3D(Path directory, SceneAntialiasing aa) throws IOException {
        if (!Platform.isSupported(ConditionalFeature.SCENE3D))
            throw new AssertionError("Missing 3D support");
        var mesh = new TriangleMesh();
        mesh.getPoints().setAll(-40, 36, 0, 40, 36, 0, 0, -36, 0);
        mesh.getTexCoords().setAll(0, 0, 1, 0, .5f, 1);
        mesh.getFaces().setAll(0, 0, 1, 1, 2, 2);
        var triangle = new MeshView(mesh);
        var material = new PhongMaterial(Color.WHITE);
        material.setDiffuseMap(solid(Color.SEAGREEN));
        material.setSpecularMap(solid(Color.GRAY));
        material.setBumpMap(solid(Color.rgb(128, 128, 255)));
        material.setSelfIlluminationMap(solid(Color.rgb(5, 10, 20)));
        var box = new Box(68, 60, 40);
        var cylinder = new Cylinder(33, 60);
        cylinder.setRotationAxis(Rotate.X_AXIS);
        cylinder.setRotate(24);
        var shapes = new Shape3D[] { box, new Sphere(36), cylinder, triangle };
        var root = new Group();
        for (int n = 0; n < shapes.length; n++) {
            var shape = shapes[n];
            shape.setMaterial(material);
            shape.setTranslateX(55 + n * 110);
            shape.setTranslateY(60);
            root.getChildren().add(shape);
        }
        var behind = new Box(32, 32, 8);
        behind.setTranslateX(55);
        behind.setTranslateY(60);
        behind.setTranslateZ(36);
        behind.setMaterial(new PhongMaterial(Color.RED));
        var point = new PointLight(Color.WHITE);
        point.setTranslateX(220);
        point.setTranslateY(15);
        point.setTranslateZ(-200);
        root.getChildren().addAll(behind, point, new AmbientLight(Color.rgb(90, 90, 90)));
        var sub = new SubScene(root, 440, 120, true, aa);
        sub.setFill(Color.BLACK);
        sub.setCamera(new ParallelCamera());
        var scene = new Scene(new Group(sub), 440, 120);
        var image = scene.snapshot(null);
        SnapshotPNG.write(directory.resolve("phong-" + aa + ".png"), image);
        for (int x = 55; x < 440; x += 110) {
            var color = image.getPixelReader().getColor(x, 60);
            if (color.getGreen() < 0.12 || color.getGreen() <= color.getRed()) {
                throw new AssertionError(
                        "Missing or occluded shape at " + x + " with " + aa + " (pixel " + color + ")");
            }
        }
        triangle.setCullFace(CullFace.FRONT);
        var background = scene.snapshot(null).getPixelReader().getArgb(385, 60);
        if (background != 0xff000000)
            throw new AssertionError("Front face was not culled");
        System.out.println("Verified Phong shading, texture maps, depth and culling with " + aa);
    }
}
