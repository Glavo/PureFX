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

package org.glavo.purefx.internal.glass;

import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import java.io.UncheckedIOException;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/// Straight-alpha BGRA pixels for desktop image exchange.
public record GlassPNG(int width, int height, byte[] bgra) {
    private static final byte[] TYPE_IHDR = "IHDR".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] TYPE_IDAT = "IDAT".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] TYPE_IEND = "IEND".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] EMPTY = new byte[0];

    public static GlassPNG decode(byte[] png) {
        Image image = new Image(new ByteArrayInputStream(png));
        if (image.isError())
            throw new IllegalArgumentException("Invalid clipboard image", image.getException());
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        byte[] data = new byte[Math.multiplyExact(Math.multiplyExact(width, height), 4)];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getByteBgraInstance(), data, 0, width * 4);
        return new GlassPNG(width, height, data);
    }

    public static byte[] encode(int width, int height, byte[] bgra) {
        return encode(width, height, bgra, Deflater.DEFAULT_COMPRESSION);
    }

    public static byte[] encode(int width, int height, byte[] bgra, int compressionLevel) {
        if (width <= 0 || height <= 0 || (long) width * height != bgra.length / 4 || bgra.length % 4 != 0)
            throw new IllegalArgumentException("Invalid BGRA dimensions");
        int estimated = Math.max(4096, Math.min(width * height / 2, 16 << 20));
        var buffer = new ByteArrayOutputStream(estimated);
        var crc = new CRC32();
        try (var out = new DataOutputStream(buffer)) {
            out.writeLong(0x89504e470d0a1a0aL);
            var header = ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8).put((byte) 6);
            chunk(out, TYPE_IHDR, header.array(), crc);

            var data = new ByteArrayOutputStream(estimated);
            var compressor = new Deflater(compressionLevel);
            try {
                try (var deflater = new DeflaterOutputStream(data, compressor, 65536)) {
                    byte[] row = new byte[1 + width * 4];
                    for (int y = 0; y < height; y++) {
                        System.arraycopy(bgra, y * width * 4, row, 1, width * 4);
                        for (int i = 1; i < row.length; i += 4) {
                            byte blue = row[i];
                            row[i] = row[i + 2];
                            row[i + 2] = blue;
                        }
                        deflater.write(row);
                    }
                }
            } finally {
                compressor.end();
            }
            chunk(out, TYPE_IDAT, data.toByteArray(), crc);
            chunk(out, TYPE_IEND, EMPTY, crc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return buffer.toByteArray();
    }

    private static void chunk(DataOutputStream out, byte[] type, byte[] data, CRC32 crc) throws IOException {
        crc.reset();
        crc.update(type);
        crc.update(data);
        out.writeInt(data.length);
        out.write(type);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }
}
