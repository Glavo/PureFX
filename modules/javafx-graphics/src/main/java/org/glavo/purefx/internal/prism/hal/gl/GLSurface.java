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

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandCaption;
import org.glavo.purefx.internal.prism.hal.HALSurface;
import org.glavo.purefx.internal.prism.hal.HALTexture;

import java.lang.foreign.Arena;

import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;

final class GLSurface extends GLResource implements HALSurface {
    private final GLPlatform.NativeSurface surface;
    private final int top;
    private GLTexture caption;
    private int width;
    private int height;

    GLSurface(GLDevice device, NativeHandleCapability handles, int width, int height) {
        super(device);
        top = handles.nativeTopInset();
        this.width = width;
        this.height = height;
        try {
            surface = device.platform.createSurface(handles, width, height);
        } finally {
            device.makeDeviceContextCurrent();
        }
    }

    @Override
    public void resize(int width, int height) {
        require(device);
        if (width <= 0 || height <= 0)
            throw new IllegalArgumentException("Invalid surface size");
        surface.resize(width, height);
        this.width = width;
        this.height = height;
    }

    private void updateCaption() {
        if (caption != null && caption.width() == width)
            return;
        if (caption != null) {
            caption.close();
            caption = null;
        }
        var image = (GLTexture) device.createTexture(HALTexture.Format.BGRA8, width, top, true, 1);
        try (var arena = Arena.ofConfined()) {
            var pixels = arena.allocate(4L * width * top, 4);
            WaylandCaption.paint(pixels, width, top);
            image.upload(0, 0, width, top, pixels.asByteBuffer(), 4 * width);
            caption = image;
        } catch (Throwable failure) {
            image.close();
            throw failure;
        }
    }

    @Override
    public void present(HALTexture source, boolean vsync, int x, int y, int w, int h) {
        require(device);
        var image = (GLTexture) source;
        image.require(device);
        if (top > 0)
            updateCaption();
        try {
            if (device.currentSurface != this) {
                surface.makeCurrent();
                device.currentSurface = this;
                device.encoder.invalidateState();
            }
            // A swap may discard the entire default buffer, even for partial scene repaints.
            gl.disable(GL_SCISSOR_TEST);
            device.encoder.invalidateScissor();
            if (gl.profile.hasGL3()) {
                gl.bindFramebuffer(GL_READ_FRAMEBUFFER, image.readFramebuffer());
                gl.bindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
                gl.blitFramebuffer(0, image.height(), image.width(), 0, 0, 0, width, height, GL_COLOR_BUFFER_BIT,
                        GL_NEAREST);
                if (caption != null) {
                    gl.bindFramebuffer(GL_READ_FRAMEBUFFER, caption.readFramebuffer());
                    gl.blitFramebuffer(0, top, width, 0, 0, height, width, height + top, GL_COLOR_BUFFER_BIT, GL_NEAREST);
                }
            } else {
                device.encoder.copy(image, 0, width, height + top, 0, image.height(), image.width(), 0,
                        0, 0, width, height);
                if (caption != null)
                    device.encoder.copy(caption, 0, width, height + top, 0, top, width, 0,
                            0, height, width, height + top);
            }
            if (GLCommandEncoder.DEBUG)
                device.checkError("Present");
            surface.swapBuffers(vsync);
        } finally {
            device.encoder.restoreTarget();
        }
    }

    @Override
    void destroy() {
        try {
            if (caption != null)
                caption.close();
        } finally {
            if (device.currentSurface == this)
                device.makeDeviceContextCurrent();
            surface.close();
        }
    }
}
