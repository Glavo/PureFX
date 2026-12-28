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

package test.media;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.media.AudioClip;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.util.Duration;
import org.glavo.purefx.internal.media.PureMediaRuntime;
import org.glavo.purefx.internal.media.dsp.WavDecoder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class MediaPlayerHeadlessTest {
    @BeforeAll static void start() {
        System.setProperty("purefx.media.backend", "synthetic,wav");
        System.setProperty("purefx.media.audio", "null");
        PureMediaRuntime.getDefault().resetBackends();
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stop() {
        Platform.exit();
    }

    private static <T> T fx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    @Test void lifecycleSeekLoopMarkerSpectrumAndSnapshot() throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        CountDownLatch playing = new CountDownLatch(1);
        CountDownLatch paused = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        CountDownLatch marker = new CountDownLatch(1);
        CountDownLatch spectrum = new CountDownLatch(1);
        AtomicInteger repeats = new AtomicInteger();
        CountDownLatch endOfMedia = new CountDownLatch(1);

        MediaPlayer player = fx(() -> {
            Media media = new Media("synthetic://clip?width=64&height=48&fps=30&duration=0.45&pattern=moving&color=ff0000&freq=1000");
            media.getMarkers().put("mid", Duration.millis(120));
            MediaPlayer mp = new MediaPlayer(media);
            mp.setCycleCount(2);
            mp.setAudioSpectrumInterval(0.05);
            mp.setAudioSpectrumListener((ts, dur, mags, phases) -> spectrum.countDown());
            mp.setOnReady(ready::countDown);
            mp.setOnPlaying(playing::countDown);
            mp.setOnPaused(paused::countDown);
            mp.setOnStopped(stopped::countDown);
            mp.setOnMarker(evt -> {
                if ("mid".equals(evt.getMarker().getKey())) marker.countDown();
            });
            mp.setOnRepeat(repeats::incrementAndGet);
            mp.setOnEndOfMedia(endOfMedia::countDown);
            return mp;
        });

        assertTrue(ready.await(5, TimeUnit.SECONDS), "Player did not reach READY");
        MediaView view = fx(() -> {
            MediaView mv = new MediaView(player);
            new Scene(new StackPane(mv), 64, 48);
            return mv;
        });

        fx(() -> {
            player.getAudioEqualizer().setEnabled(true);
            player.getAudioEqualizer().getBands().get(5).setGain(6.0);
            player.play();
            return null;
        });
        assertTrue(playing.await(5, TimeUnit.SECONDS), "Player did not reach PLAYING");
        assertTrue(marker.await(5, TimeUnit.SECONDS), "Marker event not fired");
        assertTrue(spectrum.await(5, TimeUnit.SECONDS), "Spectrum event not fired");

        WritableImage snap1 = fx(() -> view.snapshot(null, null));
        int px1 = snap1.getPixelReader().getArgb(32, 24);
        assertEquals(0xFF, (px1 >>> 24) & 0xff, "Expected opaque alpha");
        assertEquals(0xFF, (px1 >>> 16) & 0xff, "Expected red channel 0xFF");

        // Pause, seek to t=0.35s, and verify blue phase byte updated.
        fx(() -> {
            player.pause();
            return null;
        });
        assertTrue(paused.await(5, TimeUnit.SECONDS), "Player did not reach PAUSED");
        fx(() -> {
            player.seek(Duration.millis(350));
            return null;
        });
        Thread.sleep(60);
        WritableImage snap2 = fx(() -> view.snapshot(null, null));
        int px2 = snap2.getPixelReader().getArgb(32, 24);
        int blueAfterSeek = px2 & 0xff;
        assertTrue(blueAfterSeek >= 25 && blueAfterSeek <= 55,
                "Expected blue phase ~35 after seek to 0.35s, got " + blueAfterSeek + " (argb=" + Integer.toHexString(px2) + ")");

        // Resume to finish cycle 1 and repeat cycle 2.
        fx(() -> {
            player.play();
            return null;
        });
        assertTrue(endOfMedia.await(5, TimeUnit.SECONDS), "End of media not reached");
        Thread.sleep(100);
        assertTrue(repeats.get() >= 1, "Expected at least one repeat");

        fx(() -> {
            player.stop();
            return null;
        });
        assertTrue(stopped.await(5, TimeUnit.SECONDS), "Player did not reach STOPPED");
        fx(() -> {
            player.dispose();
            return null;
        });
        assertEquals(MediaPlayer.Status.DISPOSED, fx(player::getStatus));
    }

    @Test void wavAudioClipAndUnsupportedMediaException(@TempDir Path dir) throws Exception {
        float[] pcm = new float[4000];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (float) (0.3 * Math.sin(2.0 * Math.PI * 440.0 * i / 8000.0));
        }
        Path wav = dir.resolve("tone.wav");
        Files.write(wav, WavDecoder.encodePcm16(pcm, 1, 8000));

        AudioClip clip = new AudioClip(wav.toUri().toString());
        clip.play(0.5);
        assertTrue(clip.isPlaying());
        clip.stop();
        assertFalse(clip.isPlaying());

        Path fakeMp4 = dir.resolve("unsupported.mp4");
        Files.write(fakeMp4, new byte[]{0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm'});
        MediaException ex = assertThrows(MediaException.class, () -> new Media(fakeMp4.toUri().toString()));
        assertEquals(MediaException.Type.MEDIA_UNSUPPORTED, ex.getType());

        Path missing = dir.resolve("missing.wav");
        MediaException missingEx = assertThrows(MediaException.class, () -> new Media(missing.toUri().toString()));
        assertEquals(MediaException.Type.MEDIA_UNAVAILABLE, missingEx.getType());
    }

    @Test void repeatedCreatePlayDisposeDoesNotLeakThreads() throws Exception {
        int before = Thread.activeCount();
        for (int i = 0; i < 20; i++) {
            CountDownLatch ready = new CountDownLatch(1);
            MediaPlayer mp = fx(() -> {
                MediaPlayer p = new MediaPlayer(new Media("synthetic://leak?width=32&height=24&duration=0.2"));
                p.setOnReady(ready::countDown);
                return p;
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            fx(() -> {
                mp.play();
                return null;
            });
            Thread.sleep(20);
            fx(() -> {
                mp.dispose();
                return null;
            });
        }
        Thread.sleep(100);
        int after = Thread.activeCount();
        assertTrue(after - before <= 5, "Unexpected thread growth: before=" + before + " after=" + after);
    }
}
