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

import java.nio.charset.StandardCharsets;
import javafx.scene.media.Media;
import org.glavo.purefx.internal.media.system.FFmpegBackend;
import org.glavo.purefx.internal.media.system.MediaSystemABI;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MediaSystemABITest {
    @Test void detectedFFmpegDoesNotAdvertisePlayback() {
        var probe = new FFmpegBackend(61, 61);
        assertTrue(probe.supportedContentTypes().isEmpty());
        assertFalse(probe.supportsContentType("audio/x-wav"));
        assertFalse(probe.supportsContentType("video/mp4"));
        assertFalse(probe.supportsProtocol("file"));
        assertFalse(probe.supportsProtocol("http"));
        assertFalse(probe.supportsProtocol("https"));
    }

    @Test void foreignMetadataMatchesRegisteredSignatures() throws Exception {
        String path = "/META-INF/native-image/org.glavo.purefx/javafx-media/reachability-metadata.json";
        try (var stream = Media.class.getResourceAsStream(path)) {
            assertNotNull(stream, "Missing " + path);
            String actual = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(MediaSystemABI.metadata(), actual);
        }
    }

    @Test void objcMessengerSelectsStretForCMTimeOnX64() {
        // CMTime is 24 bytes (> 16), so x86_64/amd64 must use objc_msgSend_stret.
        assertEquals("objc_msgSend_stret", MediaSystemABI.objcMessenger("x86_64", "Tpp"));
        assertEquals("objc_msgSend_stret", MediaSystemABI.objcMessenger("amd64", "Tpp"));
        assertEquals("objc_msgSend_stret", MediaSystemABI.objcMessenger("x86_64", "Rpp"));
        // arm64/aarch64 always uses objc_msgSend.
        assertEquals("objc_msgSend", MediaSystemABI.objcMessenger("aarch64", "Tpp"));
        assertEquals("objc_msgSend", MediaSystemABI.objcMessenger("arm64", "Rpp"));
        // CGSize is 16 bytes (<= 16), so both architectures use objc_msgSend.
        assertEquals("objc_msgSend", MediaSystemABI.objcMessenger("x86_64", "Spp"));
        assertEquals("objc_msgSend", MediaSystemABI.objcMessenger("aarch64", "Spp"));
    }
}
