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

import com.sun.glass.ui.Screen;
import com.sun.prism.Graphics;
import com.sun.prism.PixelFormat;
import com.sun.prism.RTTexture;
import com.sun.prism.ReadbackRenderTarget;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Objects;

final class GPURenderTarget extends GPUTexture implements RTTexture, ReadbackRenderTarget {
    private boolean opaque;

    GPURenderTarget(GPUContext context, Storage storage, WrapMode wrap, int border, int width, int height) {
        super(context, storage, PixelFormat.BYTE_BGRA_PRE, wrap, border, width, height, false);
    }

    @Override
    public Screen getAssociatedScreen() {
        return context.getAssociatedScreen();
    }

    @Override
    public Graphics createGraphics() {
        return new GPUGraphics(context, this);
    }

    @Override
    public boolean isMSAA() {
        return handle().samples() > 1;
    }

    @Override
    public boolean isOpaque() {
        return opaque;
    }

    @Override
    public void setOpaque(boolean opaque) {
        this.opaque = opaque;
    }

    @Override
    public boolean isVolatile() {
        return false;
    }

    @Override
    public RTTexture getBackBuffer() {
        return this;
    }

    @Override
    public int[] getPixels() {
        return null;
    }

    @Override
    public boolean readPixels(Buffer pixels) {
        return readPixels(pixels, getContentX(), getContentY(), getContentWidth(), getContentHeight());
    }

    @Override
    public boolean readPixels(Buffer pixels, int x, int y, int width, int height) {
        Objects.checkFromIndexSize(x, width, getPhysicalWidth());
        Objects.checkFromIndexSize(y, height, getPhysicalHeight());
        context.flushVertexBuffer();
        int length = Math.multiplyExact(width * 4, height);
        if (pixels instanceof ByteBuffer bytes && bytes.isDirect() && !bytes.isReadOnly()
                && bytes.capacity() >= length) {
            bytes.clear().limit(length);
            context.encoder.readback(handle(), x, y, width, height, bytes, width * 4);
            bytes.position(0).limit(length);
            return true;
        }
        try (var transientArena = context.transientScratchArena(length)) {
            var data = context.scratchBuffer(length, transientArena);
            context.encoder.readback(handle(), x, y, width, height, data, width * 4);
            data.position(0).limit(length);
            pixels.clear();
            if (pixels instanceof IntBuffer ints)
                ints.put(data.asIntBuffer());
            else if (pixels instanceof ByteBuffer bytes)
                bytes.put(data);
            else
                return false;
            pixels.flip();
            return true;
        }
    }
}
