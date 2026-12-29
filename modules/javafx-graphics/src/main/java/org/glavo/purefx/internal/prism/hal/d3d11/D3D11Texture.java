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

package org.glavo.purefx.internal.prism.hal.d3d11;

import org.glavo.purefx.internal.prism.hal.*;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Objects;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.COM.*;

/// The sampled image always has one sample. Multisample targets resolve on the first read after drawing.
final class D3D11Texture extends D3D11Resource implements HALTexture {
    private final int width, height, samples;
    private final Format format;
    private final int dxgi;
    private COM image, multisample, srv, rtv, depth, dsv;
    boolean dirty;

    D3D11Texture(D3D11Device device, long handle, int width, int height) {
        super(device);
        this.format = Format.BGRA8;
        this.width = width;
        this.height = height;
        this.samples = 1;
        dxgi = 87;
        try (var arena = Arena.ofConfined()) {
            var iid = ints(arena, 0x6f15aaf2, 0x4e89d208, 0x9548b49a, 0x9c4fd335);
            image = create(OpenSharedResource, device.ptr(), MemorySegment.ofAddress(handle), iid);
            srv = create(CreateShaderResourceView, device.ptr(), image.ptr(), NULL);
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    D3D11Texture(D3D11Device device, Format format, int width, int height, boolean target, int samples) {
        super(device);
        this.format = format;
        this.width = width;
        this.height = height;
        this.samples = samples;
        int max = device.info().maxTextureSize();
        if (width < 1 || height < 1 || width > max || height > max || samples > device.info().maxSamples()
                || samples > 1 && !target || (samples & (samples - 1)) != 0) {
            throw new IllegalArgumentException("Invalid D3D texture dimensions or sample count");
        }
        dxgi = switch (format) {
            case BGRA8 -> 87;
            case RGBA8 -> 28;
            case RGBA32F -> 2;
            case R8 -> 65; // Prism reads mask coverage from alpha.
            case DEPTH24_STENCIL8 -> 45;
        };
        try (var arena = Arena.ofConfined()) {
            if (format == Format.DEPTH24_STENCIL8) {
                depthView();
                return;
            }
            image = allocate(arena, dxgi, 1, 8 | (target && samples == 1 ? 32 : 0));
            srv = create(CreateShaderResourceView, device.ptr(), image.ptr(), NULL);
            if (target) {
                if (samples > 1)
                    multisample = allocate(arena, dxgi, samples, 32);
                rtv = create(CreateRenderTargetView, device.ptr(), drawImage(), NULL);
                ClearRenderTargetView.run(device.context(), rtv.ptr(), arena.allocate(16, 4));
                dirty = true;
            }
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    private COM allocate(Arena arena, int format, int count, int bind) {
        return create(CreateTexture2D, device.ptr(),
                ints(arena, width, height, 1, 1, format, count, 0, 0, bind, 0, 0), NULL);
    }

    MemorySegment depthView() {
        if (dsv == null) {
            try (var arena = Arena.ofConfined()) {
                if (depth == null)
                    depth = allocate(arena, 45, samples, 64);
                dsv = create(CreateDepthStencilView, device.ptr(), depth.ptr(), NULL);
                ClearDepthStencilView.run(device.context(), dsv.ptr(), 3, 1.0f, (byte) 0);
            }
        }
        return dsv.ptr();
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

    MemorySegment renderView() {
        if (rtv == null)
            throw new IllegalStateException("Expected a color target");
        return rtv.ptr();
    }

    private MemorySegment drawImage() {
        return multisample == null ? image.ptr() : multisample.ptr();
    }

    MemorySegment readImage() {
        if (image == null)
            throw new IllegalStateException("Expected a color image");
        if (multisample != null && dirty) {
            ResolveSubresource.run(device.context(), image.ptr(), 0, multisample.ptr(), 0, dxgi);
            dirty = false;
        }
        return image.ptr();
    }

    MemorySegment sampled() {
        readImage();
        return srv.ptr();
    }

    private void checkRect(int x, int y, int w, int h) {
        Objects.checkFromIndexSize(x, w, width);
        Objects.checkFromIndexSize(y, h, height);
    }

    @Override
    public void upload(int x, int y, int w, int h, ByteBuffer data, int stride) {
        require(device);
        checkRect(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        if (samples != 1 || image == null)
            throw new IllegalStateException("Expected a single-sample color image");
        int bytes = w * switch (format) {
            case R8 -> 1;
            case RGBA32F -> 16;
            default -> 4;
        };
        long length = (long) (h - 1) * stride + bytes;
        if (stride < bytes || data.remaining() < length)
            throw new IllegalArgumentException("Invalid texture upload");
        var src = MemorySegment.ofBuffer(data).asSlice(0, length);
        boolean needsStaging = !src.isNative();
        try (var transientArena = needsStaging ? device.transientStagingArena(length) : null) {
            if (needsStaging) {
                var staging = device.stage(length, transientArena);
                staging.copyFrom(src);
                src = staging;
            }
            var box = device.box;
            box.set(JAVA_INT, 0, x);
            box.set(JAVA_INT, 4, y);
            box.set(JAVA_INT, 8, 0);
            box.set(JAVA_INT, 12, x + w);
            box.set(JAVA_INT, 16, y + h);
            box.set(JAVA_INT, 20, 1);
            UpdateSubresource.run(device.context(), image.ptr(), 0, box, src, stride, 0);
        }
    }

    void read(int x, int y, int w, int h, ByteBuffer data, int stride) {
        checkRect(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        if (format != Format.BGRA8 && format != Format.RGBA8)
            throw new IllegalArgumentException("Expected 8-bit color");
        if (data.isReadOnly() || stride < w * 4 || data.remaining() < (long) stride * (h - 1) + w * 4) {
            throw new IllegalArgumentException("Invalid readback destination");
        }
        var dest = MemorySegment.ofBuffer(data);
        try (var arena = Arena.ofConfined();
                var staging = create(CreateTexture2D, device.ptr(),
                        ints(arena, w, h, 1, 1, dxgi, 1, 0, 3, 0, 0x20000, 0), NULL)) {
            var context = device.context();
            CopySubresourceRegion.run(context, staging.ptr(), 0, 0, 0, 0, readImage(), 0,
                    ints(arena, x, y, 0, x + w, y + h, 1));
            var mapping = arena.allocate(16, 8);
            Map.check(context, staging.ptr(), 0, 1, 0, mapping);
            try {
                long pitch = mapping.get(JAVA_INT, ADDRESS.byteSize());
                var src = mapped(mapping, pitch * h);
                for (int row = 0; row < h; row++) {
                    long offset = (long) row * stride;
                    MemorySegment.copy(src, row * pitch, dest, offset, w * 4L);
                    if (format == Format.RGBA8) {
                        for (int col = 0; col < w; col++, offset += 4) {
                            byte red = dest.get(JAVA_BYTE, offset);
                            dest.set(JAVA_BYTE, offset, dest.get(JAVA_BYTE, offset + 2));
                            dest.set(JAVA_BYTE, offset + 2, red);
                        }
                    }
                }
            } finally {
                Unmap.run(context, staging.ptr(), 0);
            }
        }
    }

    @Override
    void destroy() {
        if (device.commands != null)
            device.commands.forget(this);
        if (dsv != null)
            dsv.close();
        if (depth != null)
            depth.close();
        if (rtv != null)
            rtv.close();
        if (srv != null)
            srv.close();
        if (multisample != null)
            multisample.close();
        if (image != null)
            image.close();
    }
}
