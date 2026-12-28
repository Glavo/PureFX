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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.media.AudioClip;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.stage.Stage;
import javafx.util.Duration;

/// Desktop and headless smoke verification for {@code javafx.media}.
public final class MediaSmoke {
    private static final CompletableFuture<Void> RESULT = new CompletableFuture<>();

    public static void main(String[] args) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((t, ex) -> {
            ex.printStackTrace();
            RESULT.completeExceptionally(ex);
        });
        boolean headless = "headless".equalsIgnoreCase(System.getProperty("glass.platform"));
        String mediaFile = System.getProperty("purefx.media.file");
        String sourceUri = (mediaFile != null && !mediaFile.isBlank())
                ? mediaFile
                : "synthetic://smoke?width=160&height=120&fps=30&duration=1.5&pattern=moving&color=ff0000&freq=440";
        String wavUri = System.getProperty("purefx.media.wav");

        Platform.startup(() -> {
            try {
                if (wavUri != null && !wavUri.isBlank()) {
                    AudioClip clip = new AudioClip(wavUri);
                    clip.play(0.2);
                    clip.stop();
                    System.out.println("AudioClip smoke OK: " + wavUri);
                }

                Media media = new Media(sourceUri);
                MediaPlayer player = new MediaPlayer(media);
                MediaView view = new MediaView(player);
                view.setFitWidth(160);
                view.setFitHeight(120);
                StackPane root = new StackPane(view);
                Scene scene = new Scene(root, 160, 120);
                Stage stage = headless ? null : new Stage();
                if (stage != null) {
                    stage.setTitle("PureFX Media Smoke");
                    stage.setScene(scene);
                    stage.show();
                }

                AtomicInteger spectrumHits = new AtomicInteger();
                player.setAudioSpectrumInterval(0.05);
                player.setAudioSpectrumListener((ts, dur, mags, phases) -> spectrumHits.incrementAndGet());
                player.setOnError(() -> RESULT.completeExceptionally(
                        player.getError() != null ? player.getError() : new IllegalStateException("Media error")));
                media.setOnError(() -> RESULT.completeExceptionally(
                        media.getError() != null ? media.getError() : new IllegalStateException("Media source error")));

                CountDownLatch started = new CountDownLatch(1);
                player.setOnReady(() -> {
                    System.out.printf("READY uri=%s duration=%s size=%dx%d tracks=%d%n",
                            sourceUri, media.getDuration(), media.getWidth(), media.getHeight(), media.getTracks().size());
                    player.play();
                });
                player.setOnPlaying(() -> {
                    if (started.getCount() == 0) return;
                    started.countDown();
                    PauseTransition wait1 = new PauseTransition(Duration.millis(400));
                    wait1.setOnFinished(_ -> {
                        try {
                            WritableImage img = view.snapshot(null, null);
                            int argb = img.getPixelReader().getArgb(80, 60);
                            System.out.printf("Frame1 center=%08x time=%s spectrum=%d%n",
                                    argb, player.getCurrentTime(), spectrumHits.get());
                            if (media.getWidth() > 0 && ((argb >>> 24) & 0xff) == 0) {
                                throw new AssertionError("Expected non-transparent video frame pixel");
                            }
                            player.seek(Duration.millis(700));
                            player.pause();
                            PauseTransition wait2 = new PauseTransition(Duration.millis(200));
                            wait2.setOnFinished(_2 -> {
                                try {
                                    WritableImage img2 = view.snapshot(null, null);
                                    int argb2 = img2.getPixelReader().getArgb(80, 60);
                                    System.out.printf("Frame2 center=%08x time=%s%n", argb2, player.getCurrentTime());
                                    player.dispose();
                                    if (stage != null) stage.hide();
                                    RESULT.complete(null);
                                } catch (Throwable err) {
                                    RESULT.completeExceptionally(err);
                                }
                            });
                            wait2.play();
                        } catch (Throwable err) {
                            RESULT.completeExceptionally(err);
                        }
                    });
                    wait1.play();
                });
            } catch (Throwable err) {
                RESULT.completeExceptionally(err);
            }
        });

        try {
            RESULT.get(30, TimeUnit.SECONDS);
        } finally {
            Platform.exit();
        }
        System.out.println("Media smoke passed");
    }
}
