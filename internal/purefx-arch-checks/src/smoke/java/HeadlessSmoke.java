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

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.geometry.Point2D;
import javafx.print.Printer;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

public final class HeadlessSmoke {
    public static void main(String[] args) throws Exception {
        if (ModuleLayer.boot().findModule("java.desktop").isPresent()) {
            throw new AssertionError("Unexpected java.desktop module");
        }
        var source = new SimpleIntegerProperty(1);
        var target = new SimpleIntegerProperty();
        target.bind(source.add(1));
        source.set(41);
        if (target.get() != 42) {
            throw new AssertionError("Property binding failed");
        }

        var ready = new CompletableFuture<Void>();
        Platform.startup(() -> Platform.runLater(() -> {
            try {
                if (!Platform.isFxApplicationThread()) {
                    throw new AssertionError("Wrong event thread");
                }
                if (javafx.scene.web.WebEngine.class.getModule().isNamed()) {
                    try {
                        new javafx.scene.web.WebView();
                        throw new AssertionError("Unexpected headless browser");
                    } catch (UnsupportedOperationException expected) {
                        if (!expected.getMessage().contains("WebView")) throw expected;
                    }
                }
                checkText();
                checkControls();
                checkImage();
                if (ModuleLayer.boot().findModule("javafx.media").isPresent()) {
                    MediaSmoke.run(ready);
                } else {
                    ready.complete(null);
                }
            } catch (Throwable failure) {
                ready.completeExceptionally(failure);
            }
        }));
        try {
            ready.get(30, TimeUnit.SECONDS);
            try {
                Printer.getAllPrinters();
                throw new AssertionError("Expected printing to require java.desktop");
            } catch (UnsupportedOperationException expected) {
                if (!expected.getMessage().contains("java.desktop")) {
                    throw expected;
                }
            }
        } finally {
            Platform.exit();
        }
    }

    // Keep media types out of the verifier's reach on runtimes without javafx.media.
    private static final class MediaSmoke {
        static void run(CompletableFuture<Void> ready) {
            var media = new javafx.scene.media.Media("synthetic://jlink?width=16&height=16&duration=0.1");
            if (media.getSource() == null) {
                throw new AssertionError("Failed to initialize javafx.media");
            }
            media.setOnError(() -> ready.completeExceptionally(media.getError()));
            media.getMetadata().addListener((javafx.collections.MapChangeListener<String, Object>) change -> {
                if ("title".equals(change.getKey())) {
                    ready.complete(null);
                }
            });
        }
    }

    private static void checkText() throws IOException {
        var url = Objects.requireNonNull(HeadlessSmoke.class.getResource("/test/org/glavo/purefx/font/slice.ttf"));
        if (!url.getProtocol().equals("file")) {
            throw new AssertionError("Expected font on disk");
        }
        Font small;
        try (var stream = url.openStream()) {
            small = Font.loadFont(stream, 20);
        }
        Font large = Font.loadFont(url.toExternalForm(), 40);
        if (small == null || large == null || !small.getFamily().equals("Slice Test")
                || !small.getName().equals(large.getName()) || small.getSize() != 20 || large.getSize() != 40) {
            throw new AssertionError("Failed to load embedded font");
        }

        // The fixture advances each A by half an em.
        var text = new Text("AA");
        text.setFont(small);
        var bounds = text.getLayoutBounds();
        if (bounds.getWidth() != 20 || !(bounds.getHeight() > 0)
                || text.hitTest(new Point2D(12, bounds.getCenterY())).getCharIndex() != 1) {
            throw new AssertionError("Unexpected Text layout: " + bounds);
        }

        var span = new Text("A");
        span.setFont(large);
        var flow = new TextFlow(text, span);
        flow.autosize();
        flow.layout();
        if (flow.getWidth() != 40 || !(flow.getHeight() > bounds.getHeight())
                || flow.getHitInfo(new Point2D(25, flow.getHeight() / 2)).getCharIndex() != 2) {
            throw new AssertionError("Unexpected TextFlow layout: " + flow.getLayoutBounds());
        }
    }

    private static void checkControls() {
        if (!new Label("A").getText().equals("A") || !new TextField("AA").getText().equals("AA")
                || !new TextArea("A\nA").getText().equals("A\nA")) {
            throw new AssertionError("Failed to initialize text controls");
        }
    }

    private static void checkImage() throws IOException {
        try (var stream = HeadlessSmoke.class.getResourceAsStream("/test/com/sun/javafx/iio/jpeg/prog.jpg")) {
            var image = new Image(Objects.requireNonNull(stream));
            if (image.isError() || image.getWidth() != 43 || image.getHeight() != 35
                    || image.getPixelReader() == null || image.getPixelReader().getArgb(0, 0) >>> 24 != 255) {
                throw new AssertionError("Failed to decode progressive JPEG", image.getException());
            }
        }
    }
}
