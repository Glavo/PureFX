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

package org.glavo.purefx.internal.prism.gpu;

import com.sun.prism.MediaFrame;
import com.sun.prism.PixelFormat;
import com.sun.prism.Texture;
import com.sun.prism.impl.BaseTexture;
import com.sun.prism.impl.Disposer;
import com.sun.prism.impl.ManagedResource;
import org.glavo.purefx.internal.prism.hal.HALTexture;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.Arena;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

class GPUTexture extends BaseTexture<GPUTexture.Storage> {
    static final class Storage extends ManagedResource<GPUTexturePool.Allocation> {
        private final Release release;
        private final GPUContext context;

        Storage(GPUContext context, GPUTexturePool pool, HALTexture texture, long size) {
            super(new GPUTexturePool.Allocation(texture, size), pool);
            this.context = context;
            release = new Release(texture);
            Disposer.addRecord(this, release);
        }

        @Override
        public void free() {
            if (!context.isDisposed())
                context.flushVertexBuffer();
            release.dispose();
        }

        HALTexture handle() {
            if (resource == null)
                throw new IllegalStateException("Disposed GPU texture");
            return resource.texture();
        }
    }

    private static final class Release implements Disposer.Record {
        private HALTexture texture;

        Release(HALTexture texture) {
            this.texture = texture;
        }

        @Override
        public void dispose() {
            if (texture != null) {
                texture.close();
                texture = null;
            }
        }
    }

    final GPUContext context;

    GPUTexture(GPUContext context, Storage storage, PixelFormat format, WrapMode wrap, int border,
            int width, int height, boolean mipmap) {
        super(storage, format, border == 0 ? wrap : WrapMode.CLAMP_TO_ZERO_SIMULATED,
                storage.handle().width(), storage.handle().height(), border, border, width, height, mipmap);
        this.context = context;
    }

    private GPUTexture(GPUTexture source, WrapMode wrap) {
        super(source, wrap, source.getUseMipmap());
        context = source.context;
    }

    @Override
    protected Texture createSharedTexture(WrapMode wrap) {
        return new GPUTexture(this, wrap);
    }

    HALTexture handle() {
        return resource.handle();
    }

    @Override
    public void update(Buffer buffer, PixelFormat format, int dx, int dy, int sx, int sy,
            int width, int height, int scan, boolean skipFlush) {
        checkUpdateParams(buffer, format, dx, dy, sx, sy, width, height, scan);
        if (!skipFlush)
            context.flushVertexBuffer();
        int bpp = format.getBytesPerPixelUnit();
        int start = Math.addExact(Math.multiplyExact(sy, scan), Math.multiplyExact(sx, bpp));
        ByteBuffer data;
        int stride;
        if (format == PixelFormat.BYTE_BGRA_PRE || format == PixelFormat.BYTE_ALPHA) {
            data = ((ByteBuffer) buffer).slice(start + buffer.position(), (height - 1) * scan + width * bpp);
            stride = scan;
            handle().upload(dx + getContentX(), dy + getContentY(), width, height, data, stride);
        } else {
            stride = width * (format == PixelFormat.FLOAT_XYZW ? 16 : 4);
            int size = Math.multiplyExact(height, stride);
            try (var transientArena = context.transientScratchArena(size)) {
                data = convert(context, transientArena, buffer, format, start, scan, stride, width, height);
                handle().upload(dx + getContentX(), dy + getContentY(), width, height, data, stride);
            }
        }
    }

    static ByteBuffer convert(GPUContext context, @Nullable Arena transientArena, Buffer src, PixelFormat format,
            int start, int scan, int stride, int width, int height) {
        int size = Math.multiplyExact(height, stride);
        var bytes = context.scratchBuffer(size, transientArena);
        if (src instanceof IntBuffer ints) {
            var out = bytes.asIntBuffer();
            for (int y = 0; y < height; y++)
                out.put(y * width, ints, src.position() + (start + y * scan) / 4, width);
        } else if (src instanceof FloatBuffer floats) {
            var out = bytes.order(ByteOrder.nativeOrder()).asFloatBuffer();
            for (int y = 0; y < height; y++)
                out.put(y * width * 4, floats, src.position() + (start + y * scan) / 4, width * 4);
        } else {
            var in = (ByteBuffer) src;
            boolean rgb = format == PixelFormat.BYTE_RGB;
            if (in.hasArray()) {
                byte[] array = in.array();
                int base = in.arrayOffset() + src.position() + start;
                for (int y = 0; y < height; y++) {
                    int offset = base + y * scan;
                    for (int x = 0; x < width; x++) {
                        byte r = array[offset++];
                        byte g = rgb ? array[offset++] : r;
                        byte b = rgb ? array[offset++] : r;
                        bytes.put(b).put(g).put(r).put((byte) 255);
                    }
                }
            } else {
                for (int y = 0; y < height; y++) {
                    int offset = src.position() + start + y * scan;
                    for (int x = 0; x < width; x++) {
                        byte r = in.get(offset++);
                        byte g = rgb ? in.get(offset++) : r;
                        byte b = rgb ? in.get(offset++) : r;
                        bytes.put(b).put(g).put(r).put((byte) 255);
                    }
                }
            }
            bytes.flip();
        }
        return bytes;
    }

    @Override
    public void update(MediaFrame frame, boolean skipFlush) {
        var converted = frame.convertToFormat(getPixelFormat());
        if (converted == null)
            throw new IllegalArgumentException("Cannot convert media frame");
        try {
            var data = converted.getBufferForPlane(0);
            update(getPixelFormat() == PixelFormat.INT_ARGB_PRE ? data.asIntBuffer() : data,
                    getPixelFormat(), 0, 0, 0, 0, converted.getWidth(), converted.getHeight(),
                    converted.strideForPlane(0), skipFlush);
        } finally {
            converted.releaseFrame();
        }
    }
}
