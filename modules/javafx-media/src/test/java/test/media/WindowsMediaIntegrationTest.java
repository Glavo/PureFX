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

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.Optional;
import org.glavo.purefx.internal.media.PureMediaBackend;
import org.glavo.purefx.internal.media.PureMediaDecoder;
import org.glavo.purefx.internal.media.PureMediaRuntime;
import org.glavo.purefx.internal.media.PureMediaSource;
import org.glavo.purefx.internal.media.PureVideoBuffer;
import org.glavo.purefx.internal.media.system.MediaFoundationBackend;
import org.glavo.purefx.internal.media.system.PureAudioSink;
import org.glavo.purefx.internal.media.system.Win32AudioSink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.WINDOWS)
class WindowsMediaIntegrationTest {
    @Test
    @EnabledIfSystemProperty(named = "purefx.media.test.mp4", matches = ".+")
    void mediaFoundationDecodesMp4AndSeeks() throws Exception {
        PureMediaBackend backend = MediaFoundationBackend.create().orElseThrow();
        URI uri = Path.of(System.getProperty("purefx.media.test.mp4")).toUri();
        PureMediaSource source = new PureMediaSource(uri, "video/mp4", -1);
        try (PureMediaDecoder decoder = backend.openDecoder(source)) {
            assertTrue(decoder.hasVideo(), "Expected video stream");
            assertTrue(decoder.hasAudio(), "Expected audio stream");
            assertEquals(160, decoder.videoWidth());
            assertEquals(120, decoder.videoHeight());
            assertTrue(decoder.durationSeconds() > 1.0, "Duration: " + decoder.durationSeconds());

            PureVideoBuffer frame = decoder.nextVideoFrame();
            assertNotNull(frame, "Expected first video frame");
            try {
                ByteBuffer buf = frame.getBufferForPlane(0);
                int alpha = buf.get(3) & 0xff;
                assertEquals(0xFF, alpha, "Expected opaque alpha byte");
                boolean anyNonZero = false;
                for (int i = 0; i < buf.limit(); i += 4) {
                    if ((buf.get(i) | buf.get(i + 1) | buf.get(i + 2)) != 0) {
                        anyNonZero = true;
                        break;
                    }
                }
                assertTrue(anyNonZero, "Expected non-black video pixels");
            } finally {
                frame.releaseFrame();
            }

            // AAC encoders prepend priming silence frames; read a few chunks to verify the 440 Hz tone.
            double maxRms = 0.0;
            for (int i = 0; i < 6; i++) {
                PureMediaDecoder.AudioChunk audio = decoder.nextAudioPcm();
                if (audio == null) break;
                assertTrue(audio.frameCount() > 0);
                double sumSq = 0.0;
                for (float s : audio.samples()) sumSq += s * s;
                maxRms = Math.max(maxRms, Math.sqrt(sumSq / audio.samples().length));
            }
            assertTrue(maxRms > 0.01, "Expected audible RMS signal, got maxRms=" + maxRms);

            decoder.seek(0.7);
            PureVideoBuffer afterSeek = decoder.nextVideoFrame();
            assertNotNull(afterSeek, "Expected video frame after seek");
            afterSeek.releaseFrame();
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "purefx.media.test.mp3", matches = ".+")
    void mediaFoundationDecodesMp3() throws Exception {
        PureMediaBackend backend = MediaFoundationBackend.create().orElseThrow();
        URI uri = Path.of(System.getProperty("purefx.media.test.mp3")).toUri();
        try (PureMediaDecoder decoder = backend.openDecoder(new PureMediaSource(uri, "audio/mpeg", -1))) {
            assertFalse(decoder.hasVideo());
            assertTrue(decoder.hasAudio());
            assertTrue(decoder.durationSeconds() > 0.5);
            assertNotNull(decoder.nextAudioPcm());
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "purefx.media.test.m4a", matches = ".+")
    void mediaFoundationDecodesM4a() throws Exception {
        PureMediaBackend backend = MediaFoundationBackend.create().orElseThrow();
        URI uri = Path.of(System.getProperty("purefx.media.test.m4a")).toUri();
        try (PureMediaDecoder decoder = backend.openDecoder(new PureMediaSource(uri, "audio/x-m4a", -1))) {
            assertFalse(decoder.hasVideo());
            assertTrue(decoder.hasAudio());
            assertTrue(decoder.durationSeconds() > 0.5);
            assertNotNull(decoder.nextAudioPcm());
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "purefx.media.test.jar", matches = ".+")
    void mediaFoundationDecodesJarStreamWithoutTempFiles() throws Exception {
        PureMediaBackend backend = MediaFoundationBackend.create().orElseThrow();
        URI jarUri = URI.create(System.getProperty("purefx.media.test.jar"));
        assertTrue(backend.supportsProtocol("jar"), "Expected MF jar protocol support");
        try (PureMediaDecoder decoder = backend.openDecoder(new PureMediaSource(jarUri, "video/mp4", -1))) {
            assertTrue(decoder.hasVideo());
            assertTrue(decoder.hasAudio());
            PureVideoBuffer frame = decoder.nextVideoFrame();
            assertNotNull(frame);
            frame.releaseFrame();
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "purefx.media.test.mp4", matches = ".+")
    void wavBackendRejectsMp4Cleanly() {
        String prev = System.getProperty("purefx.media.backend");
        try {
            System.setProperty("purefx.media.backend", "wav");
            PureMediaRuntime.getDefault().resetBackends();
            URI uri = Path.of(System.getProperty("purefx.media.test.mp4")).toUri();
            assertThrows(com.sun.media.jfxmedia.MediaException.class,
                    () -> PureMediaRuntime.getDefault().selectBackend(new PureMediaSource(uri, "video/mp4", -1)));
        } finally {
            if (prev == null) System.clearProperty("purefx.media.backend");
            else System.setProperty("purefx.media.backend", prev);
            PureMediaRuntime.getDefault().resetBackends();
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "purefx.media.test.audio", matches = ".+")
    void win32AudioSinksOpenWriteAndClose() {
        float[] silence = new float[2048 * 2];
        Optional<PureAudioSink> wasapi = Win32AudioSink.openWasapi(48000, 2);
        if (wasapi.isPresent()) {
            try (PureAudioSink sink = wasapi.get()) {
                sink.write(silence, 0, 2048);
                assertTrue(sink.latencySeconds() >= 0.0);
            }
        }
        Optional<PureAudioSink> waveOut = Win32AudioSink.openWaveOut(48000, 2);
        if (waveOut.isPresent()) {
            try (PureAudioSink sink = waveOut.get()) {
                sink.write(silence, 0, 2048);
                assertTrue(sink.latencySeconds() >= 0.0);
            }
        }
    }
}
