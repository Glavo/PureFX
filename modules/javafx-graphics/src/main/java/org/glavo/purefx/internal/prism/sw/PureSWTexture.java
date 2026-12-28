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

package org.glavo.purefx.internal.prism.sw;

import com.sun.prism.MediaFrame;
import com.sun.prism.PixelFormat;
import com.sun.prism.Texture;
import com.sun.prism.impl.BaseTexture;
import com.sun.prism.impl.ManagedResource;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;

abstract class PureSWTexture extends BaseTexture<PureSWTexture.Storage> {
    final PureSWResourceFactory factory;

    static final class Storage extends ManagedResource<Object> {
        long version;
        private final PureSWContext context;

        Storage(PureSWResourceFactory factory, Object array) {
            super(array, factory.pool);
            context = factory.context;
        }

        @Override
        public void free() {
            context.flush();
            resource = null;
        }
    }

    PureSWTexture(PureSWResourceFactory factory, PixelFormat format, WrapMode wrap, int w, int h, Object pixels) {
        super(new Storage(factory, pixels), format, wrap, w, h);
        this.factory = factory;
    }

    PureSWTexture(PureSWTexture source, WrapMode wrap) {
        super(source, wrap, false);
        factory = source.factory;
    }

    private int[] reduced;
    private int reducedWidth, reducedHeight;
    private long reducedVersion;

    final int[] reduce(int[] pixels, int w, int h) {
        if (reduced == null || reducedWidth != w || reducedHeight != h) {
            reduced = new int[w * h];
            reducedWidth = w;
            reducedHeight = h;
            reducedVersion = -1;
        }
        if (this instanceof PureSWRTTexture || reducedVersion != resource.version) {
            TextureSampler.area(pixels, getPhysicalWidth(), getContentWidth(), getContentHeight(), reduced, w, h);
            reducedVersion = resource.version;
        }
        return reduced;
    }

    final Object data() {
        return resource.getResource();
    }

    @Override
    protected Texture createSharedTexture(WrapMode wrap) {
        return getPixelFormat() == PixelFormat.BYTE_ALPHA
                ? new PureSWMaskTexture(this, wrap)
                : new PureSWARGBPreTexture(this, wrap);
    }

    @Override
    public void update(Buffer buffer, PixelFormat format, int dx, int dy, int sx, int sy,
            int width, int height, int scan, boolean skipFlush) {
        checkUpdateParams(buffer, format, dx, dy, sx, sy, width, height, scan);
        factory.context.flush();
        resource.version++;
        int pitch = getPhysicalWidth();
        int offset = dy * pitch + dx;
        int start = buffer.position();
        if (format == PixelFormat.INT_ARGB_PRE) {
            IntBuffer source = (IntBuffer) buffer;
            int[] dest = (int[]) data();
            for (int y = 0; y < height; y++) {
                source.get(start + (sy + y) * (scan / 4) + sx, dest, offset + y * pitch, width);
            }
            return;
        }
        ByteBuffer source = (ByteBuffer) buffer;
        if (format == PixelFormat.BYTE_ALPHA) {
            byte[] dest = (byte[]) data();
            for (int y = 0; y < height; y++) {
                source.get(start + (sy + y) * scan + sx, dest, offset + y * pitch, width);
            }
            return;
        }
        int[] dest = (int[]) data();
        int step = format.getBytesPerPixelUnit();
        for (int y = 0; y < height; y++) {
            int pos = start + (sy + y) * scan + sx * step;
            for (int x = 0; x < width; x++, pos += step) {
                int first = source.get(pos) & 255;
                dest[offset + x] = switch (format) {
                    case BYTE_BGRA_PRE -> first | (source.get(pos + 1) & 255) << 8
                            | (source.get(pos + 2) & 255) << 16 | source.get(pos + 3) << 24;
                    case BYTE_RGB -> 0xff000000 | first << 16 | (source.get(pos + 1) & 255) << 8
                            | (source.get(pos + 2) & 255);
                    case BYTE_GRAY -> 0xff000000 | first * 0x10101;
                    default -> throw new IllegalArgumentException("Unsupported pixel format " + format);
                };
            }
            offset += pitch;
        }
    }

    @Override
    public void update(MediaFrame frame, boolean skipFlush) {
        MediaFrame converted = frame.convertToFormat(getPixelFormat());
        if (converted == null)
            throw new IllegalArgumentException("Cannot convert media frame");
        try {
            ByteBuffer bytes = converted.getBufferForPlane(0);
            Buffer source = getPixelFormat() == PixelFormat.INT_ARGB_PRE ? bytes.asIntBuffer() : bytes;
            update(source, getPixelFormat(), 0, 0, 0, 0, converted.getWidth(), converted.getHeight(),
                    converted.strideForPlane(0), skipFlush);
        } finally {
            converted.releaseFrame();
        }
    }
}
