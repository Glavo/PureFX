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

package test.com.sun.javafx.iio;

import com.sun.javafx.iio.ImageFrame;
import com.sun.javafx.iio.ImageLoadListener;
import com.sun.javafx.iio.ImageLoader;
import com.sun.javafx.iio.ImageMetadata;
import com.sun.javafx.iio.ImageStorage;
import com.sun.javafx.iio.ImageStorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class JPEGImageLoaderTest {
    private static byte[] fixture(String name) throws IOException {
        try (var input = JPEGImageLoaderTest.class.getResourceAsStream("jpeg/" + name + ".jpg")) {
            assertNotNull(input);
            return input.readAllBytes();
        }
    }

    private static ImageFrame load(byte[] jpeg) throws IOException {
        var frames = new ImageStorage().loadAll(new ByteArrayInputStream(jpeg), null, 0, 0, false, 1, false);
        assertEquals(1, frames.length);
        return frames[0];
    }

    private static int sample(ByteBuffer pixels, int offset) {
        return pixels.get(offset) & 255;
    }

    // Quality-90 encodings of a synthetic 43x35 RGB ramp, with partial right and bottom MCUs.
    @ParameterizedTest
    @ValueSource(strings = {"444", "422", "420", "440", "411", "prog", "dri", "ycck"})
    void colorRamp(String name) throws IOException {
        ImageFrame frame = load(fixture(name));
        assertEquals(ImageStorage.ImageType.RGB, frame.getImageType());
        assertEquals(43, frame.getWidth());
        assertEquals(35, frame.getHeight());
        assertEquals(43 * 3, frame.getStride());
        ByteBuffer pixels = (ByteBuffer) frame.getImageData();
        int tolerance = name.equals("411") ? 10 : 7;
        for (int y = 0; y < 35; y++) {
            for (int x = 0; x < 43; x++) {
                int index = y * frame.getStride() + x * 3;
                assertEquals(20 + x * 5, sample(pixels, index), tolerance);
                assertEquals(10 + y * 6, sample(pixels, index + 1), tolerance);
                assertEquals((x + y) * 3, sample(pixels, index + 2), tolerance);
            }
        }
    }

    @Test
    void progressiveAndRestartScansReconstructSameCoefficients() throws IOException {
        var expected = load(fixture("420")).getImageData();
        assertEquals(expected, load(fixture("prog")).getImageData());
        assertEquals(expected, load(fixture("dri")).getImageData());
    }

    @Test
    void grayscale() throws IOException {
        ImageFrame frame = load(fixture("gray"));
        assertEquals(ImageStorage.ImageType.GRAY, frame.getImageType());
        assertEquals(43, frame.getStride());
        ByteBuffer gray = (ByteBuffer) frame.getImageData();
        assertEquals(11, sample(gray, 0), 1);
        assertEquals(116, sample(gray, 17 * 43 + 21), 1);
        assertEquals(218, sample(gray, 35 * 43 - 1), 1);
    }

    @Test
    void extendedSequentialRgbAndAdobeCmyk() throws IOException {
        // Constant 8x8 blocks with exact channel values 192, 64, 32 and inverted K = 224.
        ByteBuffer rgb = (ByteBuffer) load(fixture("rgb")).getImageData();
        ByteBuffer cmyk = (ByteBuffer) load(fixture("cmyk")).getImageData();
        for (int offset = 0; offset < 8 * 8 * 3; offset += 3) {
            assertEquals(192, sample(rgb, offset));
            assertEquals(64, sample(rgb, offset + 1));
            assertEquals(32, sample(rgb, offset + 2));
            assertEquals(169, sample(cmyk, offset));
            assertEquals(56, sample(cmyk, offset + 1));
            assertEquals(28, sample(cmyk, offset + 2));
        }
    }

    @Test
    void scalingAndProgress() throws IOException {
        var progress = new ArrayList<Float>();
        var listener = new ImageLoadListener() {
            @Override
            public void imageLoadProgress(ImageLoader loader, float percent) {
                progress.add(percent);
            }

            @Override
            public void imageLoadWarning(ImageLoader loader, String message) {
                fail(message);
            }

            @Override
            public void imageLoadMetaData(ImageLoader loader, ImageMetadata metadata) {
                assertEquals(20, metadata.imageWidth);
                assertEquals(16, metadata.imageHeight);
            }
        };
        var input = new ByteArrayInputStream(fixture("prog"));
        var frame = new ImageStorage().loadAll(input, listener, 20, 20, true, 2, true)[0];
        assertEquals(20, frame.getWidth());
        assertEquals(16, frame.getHeight());
        assertEquals(1.0f, frame.getPixelScale());
        assertTrue(progress.size() > 2);
        assertEquals(0f, progress.getFirst());
        assertEquals(100f, progress.getLast());
        for (int i = 1; i < progress.size(); i++) {
            assertTrue(progress.get(i) > progress.get(i - 1));
        }
    }

    private static int marker(byte[] bytes, int code) {
        for (int i = 0; i < bytes.length - 1; i++) {
            if (bytes[i] == -1 && (bytes[i + 1] & 255) == code) {
                return i;
            }
        }
        throw new AssertionError("Missing test marker: " + code);
    }

    private static void reject(byte[] bytes) {
        var error = assertThrows(ImageStorageException.class, () -> load(bytes));
        assertInstanceOf(IOException.class, error.getCause());
    }

    @Test
    void rejectsMalformedStreams() throws IOException {
        var progressive = fixture("prog");
        reject(Arrays.copyOf(progressive, progressive.length - 3));
        var restart = fixture("dri");
        restart[marker(restart, 0xd0) + 1] = (byte) 0xd3;
        reject(restart);
        var oversized = fixture("420");
        int frame = marker(oversized, 0xc0);
        Arrays.fill(oversized, frame + 5, frame + 9, (byte) 0xff);
        reject(oversized);
        var huffman = fixture("gray");
        huffman[marker(huffman, 0xc4) + 5] = 3;
        reject(huffman);
        var quantization = fixture("gray");
        quantization[marker(quantization, 0xdb) + 5] = 0;
        reject(quantization);
        var badScan = fixture("prog");
        badScan[marker(badScan, 0xda) + 11] = 1;
        reject(badScan);
    }
}
