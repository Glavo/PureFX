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
import com.sun.javafx.tk.quantum.WindowStageShim;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.stage.Popup;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.glavo.purefx.internal.glass.PureGlassWindow;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import test.util.Util;
import test.util.memory.JMemoryBuddy;

import java.lang.ref.WeakReference;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "purefx.xdg.backend", matches = "wayland")
class WaylandWindowTest {
    @BeforeAll
    static void start() {
        var started = new CountDownLatch(1);
        Util.startup(started, () -> {
            Platform.setImplicitExit(false);
            started.countDown();
        });
    }

    @AfterAll
    static void stop() {
        Util.shutdown();
    }

    @Test
    void preservesTransparentStageAndPopup() {
        Util.runAndWait(() -> {
            assertTrue(Platform.isSupported(ConditionalFeature.TRANSPARENT_WINDOW));
            var stage = new Stage(StageStyle.TRANSPARENT);
            stage.setScene(new Scene(new Group(new Rectangle(40, 40)), 160, 120, Color.TRANSPARENT));
            stage.setX(100);
            stage.setY(80);
            stage.show();
            var popup = new Popup();
            popup.getContent().add(new Rectangle(20, 20));
            popup.show(stage, stage.getX() + 20, stage.getY() + 20);

            var windows = Window.getWindowsClone();
            assertEquals(2, windows.size());
            var owner = windows.stream().filter(w -> !w.isPopup()).findFirst().orElseThrow();
            var child = windows.stream().filter(Window::isPopup).findFirst().orElseThrow();
            assertEquals(20, (child.getX() - owner.getX()) / owner.getScreen().getPlatformScaleX(), 1);
            assertEquals(20, (child.getY() - owner.getY()) / owner.getScreen().getPlatformScaleY(), 1);
            assertTrue(windows.stream().allMatch(Window::isTransparentWindow));

            var next = new Popup();
            next.getContent().add(new Rectangle(30, 30));
            next.show(stage, stage.getX() + 30, stage.getY() + 30);
            popup.hide();
            assertTrue(next.isShowing());
            next.hide();
            assertEquals(1, Window.getWindowsClone().size());
            stage.hide();
        });
    }

    @Test
    void repositionsPopupAtFractionalScale() {
        Util.runAndWait(() -> {
            String previous = System.setProperty("glass.gtk.uiScale", "1.5");
            var owner = new Stage(StageStyle.UNDECORATED);
            try {
                owner.setScene(new Scene(new Group(), 320, 200));
                owner.setX(120);
                owner.setY(90);
                owner.show();
                var popup = new Popup();
                popup.getContent().add(new Rectangle(40, 30));
                popup.show(owner, owner.getX(), owner.getY());

                var child = Window.getWindowsClone().stream().filter(Window::isPopup).findFirst().orElseThrow();
                child.setBounds((float) owner.getX() + 130, (float) owner.getY() + 30,
                        true, true, -1, -1, -1, -1, 0, 0);
                assertEquals(owner.getX() + 130, child.getScreen().fromPlatformX(child.getX()), 1);
                assertEquals(owner.getY() + 30, child.getScreen().fromPlatformY(child.getY()), 1);
            } finally {
                owner.hide();
                if (previous == null) System.clearProperty("glass.gtk.uiScale");
                else System.setProperty("glass.gtk.uiScale", previous);
            }
        });
    }

    @Test
    void updatesAndClearsWindowIcon() {
        Util.runAndWait(() -> {
            var window = new Stage(StageStyle.UNDECORATED);
            window.setScene(new Scene(new Group(), 160, 120));
            var icon = new WritableImage(32, 32);
            icon.getPixelWriter().setColor(0, 0, Color.color(1, 0, 0, 0.5));
            window.getIcons().add(icon);
            window.show();
            window.getIcons().setAll(new WritableImage(64, 64));
            window.getIcons().clear();
            window.hide();
        });
    }

    private Stage stage;
    private Popup popup;
    private Popup nextPopup;

    @Test
    void closedSurfaceReleasesWindowCallbacks() {
        var surface = new AtomicReference<Object>();
        var closed = new AtomicReference<WeakReference<Stage>>();
        Util.runAndWait(() -> {
            var window = new Stage(StageStyle.EXTENDED);
            window.setScene(new Scene(new Group(), 160, 120));
            window.show();
            try {
                var glass = (PureGlassWindow) Window.getWindowsClone().getFirst();
                surface.set(glass.nativeSurface());
                closed.set(new WeakReference<>(window));
            } finally {
                window.hide();
            }
        });

        // A native surface can outlive the Glass window while events are pending.
        JMemoryBuddy.assertCollectable(closed.get());
        var peer = new WeakReference<>(surface.getAndSet(null));
        JMemoryBuddy.assertCollectable(peer);
    }

    @Test
    void closesPresentationWorkerWithSurface() {
        Util.runAndWait(() -> {
            var window = new Stage(StageStyle.UNDECORATED);
            window.setScene(new Scene(new Group(), 160, 120));
            window.show();
            try {
                var glass = (PureGlassWindow) Window.getWindowsClone().getFirst();
                var worker = glass.snapshotSurface().presentationExecutor();
                assertNotNull(worker);
                assertSame(worker, glass.snapshotSurface().presentationExecutor());
                var call = CompletableFuture.supplyAsync(Thread::currentThread, worker);
                window.hide();
                assertTrue(call.isDone());
                assertNotSame(Thread.currentThread(), call.join());
                assertThrows(RejectedExecutionException.class, () -> worker.execute(() -> {}));
            } finally {
                window.hide();
            }
        });
    }

    @Test
    void hidesOlderPopupFromQueuedPaintsBeforeSceneDetaches() {
        Util.runAndWait(() -> {
            stage = new Stage(StageStyle.UNDECORATED);
            stage.setScene(new Scene(new Group(), 160, 120));
            stage.show();
            popup = new Popup();
            popup.getContent().add(new Rectangle(48, 48));
            popup.show(stage, stage.getX() + 20, stage.getY() + 20);
        });
        try {
            Util.waitForIdle(popup.getScene(), 3);
            Util.runAndWait(() -> {
                nextPopup = new Popup();
                nextPopup.getContent().add(new Rectangle(48, 48));
                nextPopup.show(stage, stage.getX() + 30, stage.getY() + 30);
            });
            Util.waitForIdle(nextPopup.getScene(), 3);
            Util.runAndWait(() -> {
                assertTrue(WindowStageShim.isVisibleToPainter(popup));
                var visibleOnHide = new CompletableFuture<Boolean>();
                popup.setOnHidden(e -> visibleOnHide.complete(WindowStageShim.isVisibleToPainter(popup)));
                popup.hide();
                assertEquals(Boolean.FALSE, visibleOnHide.getNow(null));
                assertTrue(WindowStageShim.isVisibleToPainter(nextPopup));
            });
        } finally {
            Util.runAndWait(stage::hide);
        }
    }

    @Test
    void presentsAndReadsBackWhileRecyclingPopupSurfaces() {
        var tile = new Rectangle(48, 48, Color.BLUE);
        Util.runAndWait(() -> {
            popup = new Popup();
            stage = new Stage(StageStyle.UNDECORATED);
            stage.setScene(new Scene(new Group(tile), 160, 120));
            stage.show();
            popup.getContent().add(new Rectangle(24, 24, Color.GREEN));
        });
        try {
            for (int i = 0; i < 4; i++) {
                var color = i % 2 == 0 ? Color.RED : Color.BLUE;
                Util.runAndWait(() -> {
                    tile.setFill(color);
                    stage.setWidth(color == Color.RED ? 180 : 160);
                    popup.show(stage, stage.getX() + 64, stage.getY() + 48);
                });
                Util.waitForIdle(stage.getScene(), 3);
                Util.runAndWait(() -> {
                    popup.hide();
                    var image = stage.getScene().snapshot(null);
                    assertEquals(color, image.getPixelReader().getColor(20, 20));
                });
            }
        } finally {
            Util.runAndWait(stage::hide);
        }
    }

    @Test
    void restoresWindowedSizeAfterFullscreen() {
        var entered = new CountDownLatch(1);
        var restored = new CountDownLatch(1);
        Util.runAndWait(() -> {
            stage = new Stage(StageStyle.UNDECORATED);
            stage.setScene(new Scene(new Group(), 320, 200));
            stage.show();
            stage.widthProperty().addListener((obs, old, width) -> {
                if (width.doubleValue() > 320) entered.countDown();
                if (entered.getCount() == 0 && width.doubleValue() == 320) restored.countDown();
            });
        });
        try {
            Util.waitForIdle(stage.getScene());
            Util.runAndWait(() -> stage.setFullScreen(true));
            assertTrue(Util.await(entered), "Expected fullscreen configure");
            Util.runAndWait(() -> stage.setFullScreen(false));
            assertTrue(Util.await(restored), "Expected windowed configure");
            Util.runAndWait(() -> {
                assertEquals(320, stage.getWidth());
                assertEquals(200, stage.getHeight());
            });
        } finally {
            Util.runAndWait(stage::hide);
        }
    }
}
