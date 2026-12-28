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

import com.sun.glass.ui.Screen;
import com.sun.javafx.geom.Rectangle;
import com.sun.prism.PixelFormat;
import com.sun.prism.RTTexture;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Objects;

public class PureSWRTTexture extends PureSWARGBPreTexture implements RTTexture {
    final IntDamageRegion damage = new IntDamageRegion();
    private boolean opaque;
    private RasterCommands commands;
    private Software3DRasterizer scene;

    PureSWRTTexture(PureSWResourceFactory factory, WrapMode wrap, int width, int height) {
        super(factory, PixelFormat.INT_ARGB_PRE, wrap, width, height);
    }

    RasterCommands commands() {
        if (commands == null)
            commands = new RasterCommands(this);
        return commands;
    }

    Software3DRasterizer scene() {
        if (scene == null)
            scene = new Software3DRasterizer(this);
        factory.context.activate(scene);
        return scene;
    }

    void clearDepth(Rectangle clip) {
        if (scene != null)
            scene.clearDepth(clip);
    }

    public void flush() {
        if (scene != null)
            scene.flush();
        if (commands != null)
            commands.flush();
    }

    @Override
    public int[] getPixels() {
        factory.context.flush();
        return (int[]) data();
    }

    @Override
    public boolean readPixels(Buffer buffer) {
        return readPixels(buffer, 0, 0, getContentWidth(), getContentHeight());
    }

    @Override
    public boolean readPixels(Buffer buffer, int x, int y, int width, int height) {
        Objects.checkFromIndexSize(x, width, getContentWidth());
        Objects.checkFromIndexSize(y, height, getContentHeight());
        int[] pixels = getPixels();
        int stride = getPhysicalWidth();
        buffer.clear();
        if (buffer instanceof IntBuffer ints) {
            for (int row = y; row < y + height; row++)
                ints.put(pixels, row * stride + x, width);
        } else if (buffer instanceof ByteBuffer bytes) {
            for (int row = y; row < y + height; row++) {
                int start = row * stride + x;
                for (int pos = start; pos < start + width; pos++) {
                    int c = pixels[pos];
                    bytes.put((byte) c).put((byte) (c >> 8)).put((byte) (c >> 16)).put((byte) (c >> 24));
                }
            }
        } else {
            return false;
        }
        buffer.rewind();
        return true;
    }

    @Override
    public PureSWGraphics createGraphics() {
        return new PureSWGraphics(this);
    }

    @Override
    public Screen getAssociatedScreen() {
        return factory.getScreen();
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
    public boolean isMSAA() {
        return false;
    }
}
