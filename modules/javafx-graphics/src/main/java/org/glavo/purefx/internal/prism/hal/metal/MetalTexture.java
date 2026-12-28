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

package org.glavo.purefx.internal.prism.hal.metal;

import org.glavo.purefx.internal.prism.hal.PureGPUTexture;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Objects;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.prism.hal.metal.MetalCalls.*;

final class MetalTexture extends MetalResource implements PureGPUTexture {
    private final Format format;
    private final int width, height, samples;
    final long pixelFormat;
    final boolean renderTarget;
    MemorySegment image = NULL;
    MemorySegment multisample = NULL;
    private MemorySegment depth = NULL;

    MetalTexture(MetalDevice device, Format format, int width, int height, boolean renderTarget, int samples) {
        super(device);
        int limit = device.info().maxTextureSize();
        if (width <= 0 || height <= 0 || width > limit || height > limit)
            throw new IllegalArgumentException("Invalid extent");
        if (samples != 1 && (!renderTarget || (samples != 2 && samples != 4) || samples > device.info().maxSamples()))
            throw new IllegalArgumentException("Invalid sample count");
        this.width = width;
        this.height = height;
        this.format = format;
        this.samples = samples;
        this.renderTarget = renderTarget;
        pixelFormat = switch (format) {
            case BGRA8, R8 -> 80;
            case RGBA8 -> 70;
            case RGBA32F -> 125;
            case DEPTH24_STENCIL8 -> responds(device.handle, "isDepth24Stencil8PixelFormatSupported")
                    && flag(device.handle, "isDepth24Stencil8PixelFormatSupported") ? 255 : 260;
        };
        try (var ignored = pool()) {
            if (format == Format.DEPTH24_STENCIL8) {
                image = create(pixelFormat, samples, 4);
                return;
            }
            image = create(pixelFormat, 1, 5);
            if (samples > 1)
                multisample = create(pixelFormat, samples, 4);
            device.encoder().initialize(this);
        } catch (Throwable failure) {
            destroy();
            throw failure;
        }
    }

    private MemorySegment create(long type, int count, int usage) {
        var desc = descriptor("MTLTextureDescriptor");
        try {
            property(desc, "setTextureType:", count > 1 ? 4 : 2);
            property(desc, "setPixelFormat:", type);
            property(desc, "setWidth:", width);
            property(desc, "setHeight:", height);
            property(desc, "setSampleCount:", count);
            property(desc, "setStorageMode:", 2);
            property(desc, "setUsage:", usage);
            return require(ptr(device.handle, "newTextureWithDescriptor:", desc), "texture");
        } finally {
            release(desc);
        }
    }

    MemorySegment depth() {
        if (depth.address() == 0)
            depth = create(252, samples, 4);
        return depth;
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
        return samples;
    }

    void checkRect(int x, int y, int w, int h) {
        Objects.checkFromIndexSize(x, w, width);
        Objects.checkFromIndexSize(y, h, height);
    }

    static int pitch(int bytes) {
        return Math.addExact(bytes, 255) & -256;
    }

    static void checkData(ByteBuffer data, int stride, int row, int h) {
        if (stride < row || (long) stride * (h - 1) + row > data.remaining())
            throw new IllegalArgumentException("Invalid Metal transfer stride or data size");
    }

    @Override
    public void upload(int x, int y, int w, int h, ByteBuffer data, int stride) {
        check(device);
        checkRect(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        if (samples > 1 || format == Format.DEPTH24_STENCIL8)
            throw new IllegalArgumentException("Cannot upload multisample or depth data");
        int row = w * (format == Format.RGBA32F ? 16 : 4);
        checkData(data, stride, format == Format.R8 ? w : row, h);
        int pitch = pitch(row);
        long bytes = (long) pitch * h;
        var staging = buffer(device.handle, bytes);
        try (var arena = Arena.ofConfined(); var ignored = pool()) {
            var out = ptr(staging, "contents").reinterpret(bytes);
            var in = MemorySegment.ofBuffer(data);
            for (int i = 0; i < h; i++) {
                long offset = (long) i * pitch;
                if (format == Format.R8) {
                    // All Prism coverage shaders read the alpha component.
                    for (int j = 0; j < w; j++) {
                        int alpha = in.get(JAVA_BYTE, (long) i * stride + j) & 255;
                        out.set(JAVA_INT, offset + 4L * j, alpha << 24);
                    }
                } else
                    MemorySegment.copy(in, (long) i * stride, out, offset, row);
            }
            var blit = device.encoder().blitEncoder();
            try {
                command(Operation.UPLOAD, blit, "copyFromBuffer:sourceOffset:sourceBytesPerRow:sourceBytesPerImage:"
                        + "sourceSize:toTexture:destinationSlice:destinationLevel:destinationOrigin:",
                        staging, 0L, (long) pitch, bytes, arena.allocateFrom(JAVA_LONG, w, h, 1),
                        image, 0L, 0L, arena.allocateFrom(JAVA_LONG, x, y, 0));
            } finally {
                send(blit, "endEncoding");
            }
        } finally {
            release(staging);
        }
    }

    void read(int x, int y, int w, int h, ByteBuffer data, int stride) {
        checkRect(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        if (data.isReadOnly() || format == Format.RGBA32F || format == Format.DEPTH24_STENCIL8)
            throw new IllegalArgumentException("Expected a writable BGRA destination and an 8-bit texture");
        int row = w * 4;
        checkData(data, stride, row, h);
        int pitch = pitch(row);
        long bytes = (long) pitch * h;
        var staging = buffer(device.handle, bytes);
        try (var arena = Arena.ofConfined(); var ignored = pool()) {
            var blit = device.encoder().blitEncoder();
            try {
                command(Operation.DOWNLOAD, blit, "copyFromTexture:sourceSlice:sourceLevel:sourceOrigin:sourceSize:"
                        + "toBuffer:destinationOffset:destinationBytesPerRow:destinationBytesPerImage:",
                        image, 0L, 0L, arena.allocateFrom(JAVA_LONG, x, y, 0), arena.allocateFrom(JAVA_LONG, w, h, 1),
                        staging, 0L, (long) pitch, bytes);
            } finally {
                send(blit, "endEncoding");
            }
            device.encoder().sync();
            var src = ptr(staging, "contents").reinterpret(bytes);
            var dst = MemorySegment.ofBuffer(data);
            for (int i = 0; i < h; i++) {
                long offset = (long) i * stride;
                MemorySegment.copy(src, (long) i * pitch, dst, offset, row);
                if (format == Format.RGBA8) {
                    for (long j = offset; j < offset + row; j += 4) {
                        byte r = dst.get(JAVA_BYTE, j);
                        dst.set(JAVA_BYTE, j, dst.get(JAVA_BYTE, j + 2));
                        dst.set(JAVA_BYTE, j + 2, r);
                    }
                }
            }
        } finally {
            release(staging);
        }
    }

    @Override
    void destroy() {
        release(depth);
        release(multisample);
        release(image);
    }
}
