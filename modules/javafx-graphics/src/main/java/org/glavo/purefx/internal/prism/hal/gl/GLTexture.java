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

package org.glavo.purefx.internal.prism.hal.gl;

import org.glavo.purefx.internal.prism.hal.HALTexture;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Objects;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;

final class GLTexture extends GLResource implements HALTexture {
    static final int TRANSFER_UNIT = 15;
    private final int width, height, samples;
    private final Format format;
    private final int bytesPerPixel;
    private final int externalFormat;
    private final int type;
    private final boolean renderTarget;
    final int name;
    private int resolved;
    private int multisample;
    private int colorBuffer;
    private int depthBuffer;
    boolean dirty;
    private final boolean expandMask;
    private int sampling = -1;

    GLTexture(GLDevice device, Format format, int width, int height, boolean renderTarget, int samples) {
        super(device);
        this.width = width;
        this.height = height;
        this.samples = samples;
        this.format = format;
        this.renderTarget = renderTarget;
        if (format == Format.DEPTH24_STENCIL8 && renderTarget)
            throw new IllegalArgumentException("Color render targets own their depth attachments");
        if (format == Format.RGBA32F && !device.floatTextures)
            throw new UnsupportedOperationException("Floating point textures unavailable");
        if (format == Format.DEPTH24_STENCIL8 && !gl.profile.hasGL3())
            throw new UnsupportedOperationException("Packed depth textures unavailable");
        // Keep both red and alpha coverage without relying on texture swizzles.
        expandMask = !gl.profile.modern && format == Format.R8;
        int internalFormat = switch (format) {
            case BGRA8, RGBA8 -> GL_RGBA8;
            case R8 -> expandMask ? GL_RGBA8 : GL_R8;
            case RGBA32F -> GL_RGBA32F;
            case DEPTH24_STENCIL8 -> GL_DEPTH24_STENCIL8;
        };
        externalFormat = switch (format) {
            case R8 -> expandMask ? GL_RGBA : GL_RED;
            case DEPTH24_STENCIL8 -> GL_DEPTH_STENCIL;
            default -> GL_RGBA;
        };
        type = switch (format) {
            case RGBA32F -> GL_FLOAT;
            case DEPTH24_STENCIL8 -> GL_UNSIGNED_INT_24_8;
            default -> GL_UNSIGNED_BYTE;
        };
        bytesPerPixel = switch (format) {
            case RGBA32F -> 16;
            case R8 -> 1;
            default -> 4;
        };

        gl.genTextures(1, device.scratch);
        name = device.scratch.get(JAVA_INT, 0);
        try {
            bindForUpload();
            if (gl.profile == GLProfile.ES2)
                internalFormat = externalFormat;
            else
                gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            if (format == Format.R8 && !expandMask)
                gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_A, GL_RED);
            gl.texImage2D(GL_TEXTURE_2D, 0, internalFormat, width, height, 0, externalFormat, type, MemorySegment.NULL);
            device.checkError("Create " + format + " texture");
            if (renderTarget) {
                gl.disable(GL_SCISSOR_TEST);
                ensureResolved();
                if (samples > 1) {
                    multisample = framebuffer();
                    colorBuffer = attachBuffer(internalFormat, GL_COLOR_ATTACHMENT0);
                    checkComplete();
                }
                gl.clearColor(0, 0, 0, 0);
                gl.clear(GL_COLOR_BUFFER_BIT);
                dirty = samples > 1;
            } else {
                // Simulated clamp-to-zero and partial initial uploads both read untouched texels.
                int stride = Math.multiplyExact(width, expandMask ? 4 : bytesPerPixel);
                int rows = Math.min(height, Math.max(1, GLDevice.MAX_STAGING_BYTES / stride));
                long emptyBytes = (long) stride * rows;
                try (var transientArena = device.transientStagingArena(emptyBytes)) {
                    var empty = device.stage(emptyBytes, transientArena).fill((byte) 0);
                    for (int y = 0; y < height; y += rows) {
                        gl.texSubImage2D(GL_TEXTURE_2D, 0, 0, y, width, Math.min(rows, height - y),
                                externalFormat, type, empty);
                    }
                }
                device.checkError("Initialize texture");
            }
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        } finally {
            gl.bindTexture(GL_TEXTURE_2D, 0);
            device.encoder.invalidateScissor();
            device.encoder.restoreTarget();
        }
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

    private void bindForUpload() {
        gl.activeTexture(GL_TEXTURE0 + device.transferUnit);
        device.encoder.invalidateActiveUnit();
        gl.bindTexture(GL_TEXTURE_2D, name);
    }

    /// GL 2.x stores filtering and wrapping on the texture, not the texture unit.
    void sampling(boolean linear, boolean repeat) {
        if (!device.repeatNPOT && (Integer.bitCount(width) != 1 || Integer.bitCount(height) != 1))
            repeat = false;
        int next = (linear ? 1 : 0) | (repeat ? 2 : 0);
        if (sampling == next)
            return;
        int filter = linear ? GL_LINEAR : GL_NEAREST;
        int wrap = repeat ? GL_REPEAT : GL_CLAMP_TO_EDGE;
        gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, wrap);
        gl.texParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, wrap);
        sampling = next;
    }

    private int framebuffer() {
        gl.genFramebuffers(1, device.scratch);
        int id = device.scratch.get(JAVA_INT, 0);
        gl.bindFramebuffer(GL_FRAMEBUFFER, id);
        return id;
    }

    private int attachBuffer(int internalFormat, int attachment) {
        gl.genRenderbuffers(1, device.scratch);
        int id = device.scratch.get(JAVA_INT, 0);
        gl.bindRenderbuffer(GL_RENDERBUFFER, id);
        if (samples > 1)
            gl.renderbufferStorageMultisample(GL_RENDERBUFFER, samples, internalFormat, width, height);
        else
            gl.renderbufferStorage(GL_RENDERBUFFER, internalFormat, width, height);
        gl.framebufferRenderbuffer(GL_FRAMEBUFFER, attachment, GL_RENDERBUFFER, id);
        return id;
    }

    private void checkComplete() {
        int status = gl.checkFramebufferStatus(GL_FRAMEBUFFER);
        device.checkError("Create framebuffer");
        if (status != GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("Incomplete framebuffer 0x" + Integer.toHexString(status));
    }

    private void ensureResolved() {
        if (resolved != 0)
            return;
        if (format == Format.DEPTH24_STENCIL8)
            throw new IllegalStateException("Depth texture is not a color target");
        resolved = framebuffer();
        gl.framebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, name, 0);
        checkComplete();
    }

    int drawFramebuffer() {
        if (!renderTarget)
            throw new IllegalArgumentException("Expected a render target");
        return samples > 1 ? multisample : resolved;
    }

    void ensureDepth() {
        if (depthBuffer != 0)
            return;
        gl.bindFramebuffer(GL_FRAMEBUFFER, drawFramebuffer());
        depthBuffer = gl.profile.hasGL3()
                ? attachBuffer(GL_DEPTH24_STENCIL8, GL_DEPTH_STENCIL_ATTACHMENT)
                : attachBuffer(GL_DEPTH_COMPONENT16, GL_DEPTH_ATTACHMENT);
        try {
            checkComplete();
            gl.disable(GL_SCISSOR_TEST);
            gl.depthMask(true);
            gl.clear(GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
        } finally {
            device.encoder.invalidateScissor();
            device.encoder.restoreTarget();
        }
    }

    /// Leaves both framebuffer bindings and the scissor enable in transfer state.
    int readFramebuffer() {
        ensureResolved();
        if (samples > 1 && dirty) {
            gl.disable(GL_SCISSOR_TEST);
            device.encoder.invalidateScissor();
            gl.bindFramebuffer(GL_READ_FRAMEBUFFER, multisample);
            gl.bindFramebuffer(GL_DRAW_FRAMEBUFFER, resolved);
            gl.blitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            dirty = false;
        }
        return resolved;
    }

    void checkRect(int x, int y, int w, int h) {
        Objects.checkFromIndexSize(x, w, width);
        Objects.checkFromIndexSize(y, h, height);
    }

    static void copyRows(MemorySegment from, int fromStride, MemorySegment to,
            int toStride, int bytes, int rows, boolean swap) {
        if (fromStride < bytes || toStride < bytes)
            throw new IllegalArgumentException("Row stride too small");
        int mask = java.nio.ByteOrder.nativeOrder() == java.nio.ByteOrder.LITTLE_ENDIAN
                ? 0x00ff00ff
                : 0xff00ff00;
        for (int row = 0; row < rows; row++) {
            long src = (long) row * fromStride;
            long dst = (long) row * toStride;
            if (!swap) {
                MemorySegment.copy(from, src, to, dst, bytes);
            } else {
                for (int i = 0; i < bytes; i += 4) {
                    int pixel = from.get(JAVA_INT_UNALIGNED, src + i);
                    to.set(JAVA_INT_UNALIGNED, dst + i, pixel & ~mask | Integer.rotateLeft(pixel & mask, 16));
                }
            }
        }
    }

    @Override
    public void upload(int x, int y, int w, int h, ByteBuffer data, int stride) {
        require(device);
        if (samples > 1)
            throw new IllegalStateException("Cannot upload to a multisampled target");
        checkRect(x, y, w, h);
        if (w == 0 || h == 0)
            return;
        int bytes = Math.multiplyExact(w, bytesPerPixel);
        if (stride < bytes || data.remaining() < (long) stride * (h - 1) + bytes)
            throw new IllegalArgumentException("GL upload source is too small");
        var source = MemorySegment.ofBuffer(data);
        boolean bgra = format == Format.BGRA8;
        boolean swap = bgra && device.info.gles();
        if (expandMask) {
            long size = (long) w * h * 4;
            try (var temporary = device.transientStagingArena(size)) {
                var pixels = device.stage(size, temporary);
                for (int row = 0; row < h; row++) {
                    for (int col = 0; col < w; col++) {
                        int alpha = source.get(java.lang.foreign.ValueLayout.JAVA_BYTE, (long) row * stride + col) & 255;
                        pixels.set(JAVA_INT_UNALIGNED, ((long) row * w + col) * 4, alpha * 0x01000001);
                    }
                }
                bindForUpload();
                gl.texSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
                gl.bindTexture(GL_TEXTURE_2D, 0);
            }
            return;
        }
        boolean useRowLength = gl.profile != GLProfile.ES2 && !swap && source.isNative()
                && stride != bytes && stride % bytesPerPixel == 0;
        boolean needsStaging = !useRowLength && (swap || !source.isNative() || stride != bytes);
        long stagedBytes = (long) bytes * h;
        try (var transientArena = needsStaging ? device.transientStagingArena(stagedBytes) : null) {
            if (needsStaging) {
                var staging = device.stage(stagedBytes, transientArena);
                copyRows(source, stride, staging, bytes, bytes, h, swap);
                source = staging;
            }
            bindForUpload();
            if (useRowLength) {
                gl.pixelStorei(GL_UNPACK_ROW_LENGTH, stride / bytesPerPixel);
                try {
                    gl.texSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, bgra ? GL_BGRA : externalFormat, type, source);
                } finally {
                    gl.pixelStorei(GL_UNPACK_ROW_LENGTH, 0);
                }
            } else {
                gl.texSubImage2D(GL_TEXTURE_2D, 0, x, y, w, h, bgra && !swap ? GL_BGRA : externalFormat, type, source);
            }
            gl.bindTexture(GL_TEXTURE_2D, 0);
        }
    }

    @Override
    void destroy() {
        device.encoder.forget(this);
        if (depthBuffer != 0)
            gl.deleteRenderbuffers(1, device.id(depthBuffer));
        if (colorBuffer != 0)
            gl.deleteRenderbuffers(1, device.id(colorBuffer));
        if (multisample != 0)
            gl.deleteFramebuffers(1, device.id(multisample));
        if (resolved != 0)
            gl.deleteFramebuffers(1, device.id(resolved));
        gl.deleteTextures(1, device.id(name));
    }
}
