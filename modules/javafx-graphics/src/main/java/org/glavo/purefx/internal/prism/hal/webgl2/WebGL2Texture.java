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

package org.glavo.purefx.internal.prism.hal.webgl2;

import org.glavo.purefx.internal.prism.hal.HALTexture;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Objects;

import static org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Batch.*;

final class WebGL2Texture extends WebGL2Resource implements HALTexture {
    private static final int TILE_SIZE = 32;
    private final Format format;
    private final int width, height, pixelSize;
    private byte[] pixels;
    boolean presented;

    WebGL2Texture(WebGL2Device device, Format format, int width, int height) {
        super(device);
        this.format = format;
        this.width = width;
        this.height = height;
        pixelSize = switch (format) {
            case R8 -> 1;
            case RGBA32F -> 16;
            default -> 4;
        };
    }

    @Override
    public Format format() {
        return format;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public int samples() {
        return 1;
    }

    int uploadedBytes() {
        return pixels == null ? 0 : pixels.length;
    }

    @Override
    void define(WebGL2Batch out) {
        out.command(TEXTURE, id, format.ordinal(), width, height);
        if (pixels != null) {
            out.command(UPLOAD, id, 0, 0, width, height);
            out.bytes(pixels);
        }
    }

    void checkRect(int x, int y, int w, int h) {
        Objects.checkFromIndexSize(x, w, width);
        Objects.checkFromIndexSize(y, h, height);
    }

    static void swapRedBlue(ByteBuffer src, int from, ByteBuffer dst, int to, int bytes) {
        for (int i = 0; i < bytes; i += 4) {
            int pixel = src.getInt(from + i);
            dst.putInt(to + i, (pixel & 0xff00ff00) | ((pixel & 0xff) << 16) | ((pixel >>> 16) & 0xff));
        }
    }

    byte[] region(int x, int y, int w, int h) {
        var packet = new WebGL2Batch();
        packet.command(UPLOAD, id, x, y, w, h);
        packet.integer(w * h * pixelSize);
        for (int i = 0; i < h; i++)
            packet.write(pixels, ((y + i) * width + x) * pixelSize, w * pixelSize);
        return packet.toByteArray();
    }

    private void capture(int x, int y, int w, int h, boolean before) {
        for (int top = y / TILE_SIZE * TILE_SIZE; top < y + h; top += TILE_SIZE) {
            for (int left = x / TILE_SIZE * TILE_SIZE; left < x + w; left += TILE_SIZE) {
                int tw = Math.min(TILE_SIZE, width - left);
                int th = Math.min(TILE_SIZE, height - top);
                var packet = device.history.tile(this, left, top, tw, th);
                if (packet == null)
                    return;
                if (!before) {
                    int stride = tw * pixelSize;
                    int offset = packet.length - th * stride;
                    for (int row = 0; row < th; row++)
                        System.arraycopy(pixels, ((top + row) * width + left) * pixelSize,
                                packet, offset + row * stride, stride);
                }
            }
        }
    }

    @Override
    public void upload(int x, int y, int w, int h, ByteBuffer data, int stride) {
        id(device);
        checkRect(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        int rowSize = w * pixelSize;
        if (stride < rowSize || data.remaining() < (long) stride * (h - 1) + rowSize)
            throw new IllegalArgumentException("Invalid WebGL 2 texture upload");
        var out = device.batch();
        if (pixels == null)
            pixels = new byte[width * height * pixelSize];
        boolean tracked = device.history.tracksUpload(id, rowSize * h);
        if (tracked)
            capture(x, y, w, h, true);
        var source = data.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        var shadow = ByteBuffer.wrap(pixels).order(ByteOrder.LITTLE_ENDIAN);
        if (out != null) {
            out.command(UPLOAD, id, x, y, w, h);
            out.integer(rowSize * h);
        }
        for (int i = 0; i < h; i++) {
            int from = source.position() + i * stride;
            int to = ((y + i) * width + x) * pixelSize;
            if (format == Format.BGRA8)
                swapRedBlue(source, from, shadow, to, rowSize);
            else
                source.get(from, pixels, to, rowSize);
            if (out != null)
                out.write(pixels, to, rowSize);
        }
        if (tracked)
            capture(x, y, w, h, false);
    }
}
