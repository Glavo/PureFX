/*
 * Copyright (c) 2010, 2024, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

package com.sun.prism.j2d;

import com.sun.glass.ui.Screen;
import com.sun.javafx.geom.Rectangle;
import com.sun.prism.Graphics;
import com.sun.prism.Presentable;
import com.sun.prism.PresentableState;
import com.sun.prism.ResourceFactory;
import com.sun.prism.Texture.WrapMode;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

abstract class PrintSurface implements Presentable {
    static PrintSurface create(BufferedImage buffer, PrintResourceFactory factory)
    {
        return new Bimg(buffer, factory);
    }


    private static class Bimg extends PrintSurface {
        private boolean opaque;
        public Bimg(java.awt.image.BufferedImage buffer,
                    PrintResourceFactory factory) {
            super(buffer, factory);
        }

        @Override
        public boolean lockResources(PresentableState pState) {
            return false;
        }

        @Override
        public boolean prepare(Rectangle dirtyregion) {
            throw new UnsupportedOperationException("cannot prepare/present on image");
        }

        @Override
        public boolean present() {
            throw new UnsupportedOperationException("cannot prepare/present on image");
        }

        @Override
        public int getContentWidth() {
            return buffer.getWidth();
        }

        @Override
        public int getContentHeight() {
            return buffer.getHeight();
        }

        @Override
        public void setOpaque(boolean opaque) {
            this.opaque = opaque;
        }

        @Override
        public boolean isOpaque() {
            return opaque;
        }
    }

    PrintResourceFactory factory;
    java.awt.image.BufferedImage buffer;
    PrintRTTexture readbackBuffer;

    PrintSurface(java.awt.image.BufferedImage buffer,
                   PrintResourceFactory factory)
    {
        this.buffer = buffer;
        this.factory = factory;
    }

    ResourceFactory getResourceFactory() {
        return factory;
    }

    @Override
    public Graphics createGraphics() {
        Graphics2D g2d = buffer.createGraphics();
        return factory.createPrintGraphics(this, g2d);
    }

    PrintRTTexture getReadbackBuffer() {
        if (readbackBuffer == null) {
            readbackBuffer = (PrintRTTexture)
                factory.createRTTexture(getContentWidth(), getContentHeight(),
                                        WrapMode.CLAMP_NOT_NEEDED);
            readbackBuffer.makePermanent();
        }
        return readbackBuffer;
    }

    BufferedImage getBackBuffer() {
        return buffer;
    }

    @Override
    public Screen getAssociatedScreen() {
        return null;
    }

    @Override
    public int getContentX() {
        return 0;
    }

    @Override
    public int getContentY() {
        return 0;
    }

    @Override
    public float getPixelScaleFactorX() {
        return 1.0f;
    }

    @Override
    public float getPixelScaleFactorY() {
        return 1.0f;
    }

    @Override
    public int getPhysicalWidth() {
        // If the buffer has not yet been created (typically that means
        // createGraphics() has not yet been called), we will plan to
        // create it at the content size initially.
        return (buffer == null) ? getContentWidth() : buffer.getWidth();
    }

    @Override
    public int getPhysicalHeight() {
        // If the buffer has not yet been created (typically that means
        // createGraphics() has not yet been called), we will plan to
        // create it at the content size initially.
        return (buffer == null) ? getContentHeight() : buffer.getHeight();
    }

    @Override public boolean isMSAA() {
        return false;
    }
}
