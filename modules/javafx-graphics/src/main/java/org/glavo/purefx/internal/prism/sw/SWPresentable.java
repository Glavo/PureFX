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

import com.sun.glass.ui.Pixels;
import com.sun.javafx.geom.Rectangle;
import com.sun.prism.Presentable;
import com.sun.prism.PresentableState;
import com.sun.prism.impl.QueuedPixelSource;

import java.nio.IntBuffer;

final class SWPresentable extends SWRTTexture implements Presentable {
    private final PresentableState state;
    private final QueuedPixelSource source = new QueuedPixelSource(false);
    private final Rectangle upload = new Rectangle();
    private Pixels frame;

    SWPresentable(PresentableState state, SWResourceFactory factory) {
        super(factory, WrapMode.CLAMP_TO_ZERO, state.getRenderWidth(), state.getRenderHeight());
        this.state = state;
        makePermanent();
    }

    @Override
    public boolean lockResources(PresentableState next) {
        return next.getRenderWidth() != getPhysicalWidth() || next.getRenderHeight() != getPhysicalHeight();
    }

    @Override
    public SWGraphics createGraphics() {
        var graphics = super.createGraphics();
        graphics.scale(getPixelScaleFactorX(), getPixelScaleFactorY());
        return graphics;
    }

    @Override
    public boolean prepare(Rectangle dirty) {
        if (state.isViewClosed())
            return false;
        int[] data = getPixels();
        if (dirty != null)
            damage.add(dirty.x, dirty.y, dirty.x + dirty.width, dirty.y + dirty.height);
        damage.copyTo(upload);
        damage.clear();
        int width = getPhysicalWidth(), height = getPhysicalHeight();
        frame = source.getUnusedPixels(width, height, getPixelScaleFactorX(), getPixelScaleFactorY());
        // Queued buffers can belong to older frames, so Glass needs a complete copy.
        ((IntBuffer) frame.getPixels()).put(0, data, 0, width * height);
        return true;
    }

    void getUploadBounds(Rectangle out) {
        out.setBounds(upload);
    }

    @Override
    public boolean present() {
        if (frame == null)
            return false;
        source.enqueuePixels(frame);
        frame = null;
        state.uploadPixels(source);
        return true;
    }

    @Override
    public float getPixelScaleFactorX() {
        return state.getRenderScaleX();
    }

    @Override
    public float getPixelScaleFactorY() {
        return state.getRenderScaleY();
    }
}
