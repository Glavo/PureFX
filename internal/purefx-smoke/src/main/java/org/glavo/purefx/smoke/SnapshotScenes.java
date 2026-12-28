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

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Slider;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.effect.DropShadow;
import javafx.scene.effect.GaussianBlur;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.io.IOException;
import java.util.Objects;

final class SnapshotScenes {
    private static final int BACKGROUND = 0xffe6ecf2;
    private static final String JPEG = "/test/com/sun/javafx/iio/jpeg/prog.jpg";
    private static final String PNG = "/test/com/sun/javafx/sg/prism/test-opaque.png";

    static Scene controls() throws IOException {
        var root = new Group();
        root.setStyle("-fx-font-size: 14px;");
        add(root, new Button("Render"), 24, 24, 130, 36);
        add(root, new TextField("Snapshot"), 178, 24, 200, 36);
        var combo = new ComboBox<>(FXCollections.observableArrayList("Modena", "Caspian"));
        combo.getSelectionModel().selectFirst();
        add(root, combo, 404, 24, 160, 36);
        add(root, new Slider(0, 100, 35), 600, 24, 240, 36);

        var table = new TableView<>(FXCollections.observableArrayList("Canvas", "Text", "Image", "Shape"));
        var column = new TableColumn<String, String>("Layer");
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue()));
        column.setPrefWidth(330);
        table.getColumns().add(column);
        table.getSelectionModel().select(2);
        add(root, table, 24, 88, 354, 212);

        var chart = new BarChart<>(new CategoryAxis(), new NumberAxis(0, 10, 2));
        chart.setId("values");
        chart.setAnimated(false);
        chart.setLegendVisible(false);
        var series = new XYChart.Series<String, Number>();
        series.getData().add(new XYChart.Data<>("A", 5));
        series.getData().add(new XYChart.Data<>("B", 9));
        series.getData().add(new XYChart.Data<>("C", 3));
        chart.getData().add(series);
        add(root, chart, 404, 80, 436, 220);

        var sample = new Text(24, 351,
                "PureFX   \u4e2d\u6587   \u0645\u0631\u062d\u0628\u0627   \ud83d\udc69\u200d\ud83d\udcbb");
        sample.setFont(Font.font(24));
        sample.setId("scripts");
        root.getChildren().add(sample);
        var embedded = new Text(720, 351, "AAAA");
        try (var stream = SnapshotScenes.class.getResourceAsStream("/test/org/glavo/purefx/font/slice.ttf")) {
            embedded.setFont(Objects.requireNonNull(Font.loadFont(stream, 20)));
        }
        root.getChildren().add(embedded);
        addImage(root, JPEG, 24);
        addImage(root, PNG, 96);

        var shadow = rect(200, 400, 96, 64, "#1b65a5");
        shadow.setEffect(new DropShadow(8, 10, 8, Color.BLACK));
        var blurred = rect(360, 400, 96, 64, "#000000");
        blurred.setEffect(new GaussianBlur(10));
        var clipped = rect(520, 392, 96, 80, "#9d2164");
        clipped.setClip(new Circle(568, 432, 32));
        root.getChildren().addAll(shadow, blurred, clipped);
        return new Scene(root, 864, 512, Color.web("#e6ecf2"));
    }

    private static void add(Group root, Region node, int x, int y, int width, int height) {
        node.setPrefSize(width, height);
        node.relocate(x, y);
        root.getChildren().add(node);
    }

    private static Rectangle rect(int x, int y, int width, int height, String color) {
        var rectangle = new Rectangle(x, y, width, height);
        rectangle.setFill(Color.web(color));
        return rectangle;
    }

    private static Image image(String resource) throws IOException {
        try (var input = Objects.requireNonNull(SnapshotScenes.class.getResourceAsStream(resource))) {
            var image = new Image(input);
            if (image.isError()) {
                throw new AssertionError("Cannot decode " + resource, image.getException());
            }
            return image;
        }
    }

    private static void addImage(Group root, String resource, int x) throws IOException {
        var view = new ImageView(image(resource));
        view.relocate(x, 408);
        root.getChildren().add(view);
    }

    static void checkControls(Scene scene, Image snapshot) throws IOException {
        var pixels = snapshot.getPixelReader();
        expect(pixels, "background", 4, 4, BACKGROUND);
        requireInk(pixels, "Button", 24, 24, 130, 36);
        requireInk(pixels, "TextField", 178, 24, 200, 36);
        requireInk(pixels, "ComboBox", 404, 24, 160, 36);
        requireInk(pixels, "Slider", 600, 24, 240, 36);
        checkTable(scene, pixels);
        checkBars(scene, pixels);
        // A fontless runtime has zero advances, but must still draw application fonts.
        if (scene.lookup("#scripts").getLayoutBounds().getWidth() > 0) {
            requireInk(pixels, "Text", 24, 320, 500, 50);
        }
        requireInk(pixels, "Embedded font", 720, 320, 64, 50);
        checkImage(pixels, JPEG, 24);
        checkImage(pixels, PNG, 96);
        expect(pixels, "shadow source", 248, 432, 0xff1b65a5);
        expect(pixels, "clip center", 568, 432, 0xff9d2164);
        expect(pixels, "clip exterior", 527, 400, BACKGROUND);
        checkFalloff(pixels, "DropShadow", 303);
        checkFalloff(pixels, "GaussianBlur", 458);
    }

    private static void checkTable(Scene scene, PixelReader pixels) {
        // The first cell's nested clip must not suppress subsequent rows.
        for (var node : scene.getRoot().lookupAll(".table-row-cell")) {
            if (node instanceof TableRow<?> row && row.getIndex() == 2 && row.isSelected()) {
                var bounds = row.localToScene(row.getLayoutBounds());
                int argb = pixels.getArgb((int) bounds.getCenterX(), (int) bounds.getCenterY());
                if (argb == BACKGROUND || argb == 0xffffffff) {
                    throw new AssertionError("Missing TableView selection at " + bounds);
                }
                return;
            }
        }
        throw new AssertionError("No selected TableView row");
    }

    private static void checkBars(Scene scene, PixelReader pixels) {
        var chart = (BarChart<?, ?>) scene.lookup("#values");
        var bars = chart.getData().getFirst().getData();
        if (bars.size() != 3)
            throw new AssertionError("Expected three chart bars");
        for (var value : bars) {
            var bar = value.getNode();
            var bounds = bar.localToScene(bar.getLayoutBounds());
            int argb = pixels.getArgb((int) bounds.getCenterX(), (int) bounds.getCenterY());
            if ((argb >> 16 & 255) <= (argb & 255) + 80) {
                throw new AssertionError("Missing Modena bar fill at " + bounds);
            }
        }
    }

    private static void checkImage(PixelReader pixels, String resource, int x) throws IOException {
        var source = image(resource);
        for (int row = 0; row < source.getHeight(); row++) {
            for (int column = 0; column < source.getWidth(); column++) {
                expect(pixels, resource, x + column, 408 + row, source.getPixelReader().getArgb(column, row));
            }
        }
    }

    private static void expect(PixelReader pixels, String label, int x, int y, int expected) {
        int actual = pixels.getArgb(x, y);
        if (actual != expected) {
            throw new AssertionError("%s at (%d,%d): expected %08x, got %08x".formatted(label, x, y, expected, actual));
        }
    }

    private static void checkFalloff(PixelReader pixels, String label, int x) {
        int pixel = pixels.getArgb(x, 432);
        int blue = pixel & 255;
        if (blue == 0 || blue >= (BACKGROUND & 255)) {
            throw new AssertionError("%s at (%d,432): expected a soft edge, got %08x".formatted(label, x, pixel));
        }
    }

    private static void requireInk(PixelReader pixels, String label, int x, int y, int width, int height) {
        int ink = 0;
        for (int row = y; row < y + height; row++) {
            for (int column = x; column < x + width; column++) {
                if (pixels.getArgb(column, row) != BACKGROUND && ++ink >= 64) {
                    return;
                }
            }
        }
        throw new AssertionError("Empty region for " + label);
    }

    // Prime-sized cells cross tile boundaries, including the partial right and bottom tiles.
    static Scene tiles() {
        var canvas = new Canvas(517, 317);
        var g = canvas.getGraphicsContext2D();
        for (int y = 0; y < 317; y += 29) {
            for (int x = 0; x < 517; x += 37) {
                g.setFill(((x / 37 + y / 29) & 1) == 0 ? Color.NAVY : Color.GOLD);
                g.fillRect(x, y, 37, 29);
            }
        }
        g.clearRect(89, 61, 257, 193);
        var horizontal = rect(18, 127, 479, 11, "#b22846");
        var vertical = rect(255, 7, 3, 303, "#327f45");
        return new Scene(new Group(canvas, horizontal, vertical), 517, 317, Color.TRANSPARENT);
    }
}
