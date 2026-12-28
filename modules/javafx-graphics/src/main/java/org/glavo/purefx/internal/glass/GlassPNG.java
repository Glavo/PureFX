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
import java.util.zip.DeflaterOutputStream;

/// Straight-alpha BGRA pixels for desktop image exchange.
public record GlassPNG(int width, int height, byte[] bgra) {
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
        if (width <= 0 || height <= 0 || (long) width * height != bgra.length / 4 || bgra.length % 4 != 0)
            throw new IllegalArgumentException("Invalid BGRA dimensions");
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            out.writeLong(0x89504e470d0a1a0aL);
            var header = ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8).put((byte) 6);
            chunk(out, "IHDR", header.array());

            var data = new ByteArrayOutputStream();
            try (var deflater = new DeflaterOutputStream(data)) {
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
            chunk(out, "IDAT", data.toByteArray());
            chunk(out, "IEND", new byte[0]);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return buffer.toByteArray();
    }

    private static void chunk(DataOutputStream out, String name, byte[] data) throws IOException {
        var type = name.getBytes(StandardCharsets.US_ASCII);
        var crc = new CRC32();
        crc.update(type);
        crc.update(data);
        out.writeInt(data.length);
        out.write(type);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }
}
