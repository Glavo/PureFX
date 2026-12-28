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

package org.glavo.purefx.internal.interop;

import com.sun.javafx.geom.BaseBounds;
import com.sun.javafx.geom.transform.BaseTransform;
import com.sun.javafx.scene.DirtyBits;
import com.sun.javafx.scene.NodeHelper;
import com.sun.javafx.sg.prism.NGNode;
import com.sun.prism.Graphics;
import com.sun.prism.Image;
import com.sun.prism.Texture;
import java.nio.ByteBuffer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javafx.scene.Node;
import org.glavo.purefx.internal.prism.gpu.PureGPUResourceFactory;

/// One mailbox per view. A dropped frame never needs an import or a fence.
public final class SharedTextureView extends com.sun.javafx.scene.AbstractNode {
    private static final class Helper extends NodeHelper {
        static final Helper INSTANCE = new Helper();

        static void init(Node node) {
            setHelper(node, INSTANCE);
        }

        @Override
        protected NGNode createPeerImpl(Node node) {
            return new NGWebView(((SharedTextureView) node).mailbox);
        }

        @Override
        protected void updatePeerImpl(Node node) {
            super.updatePeerImpl(node);
            var view = (SharedTextureView) node;
            NGWebView peer = getPeer(node);
            peer.update(view.width, view.height);
        }

        @Override
        protected boolean computeContainsImpl(Node node, double x, double y) {
            return false;
        }

        @Override
        protected BaseBounds computeGeomBoundsImpl(Node node, BaseBounds bounds, BaseTransform tx) {
            var view = (SharedTextureView) node;
            return tx.transform(bounds.deriveWithNewBounds(0, 0, 0, view.width, view.height, 0), bounds);
        }
    }

    private record Frame(int width, int height, LongSupplier handle, Supplier<ByteBuffer> pixels, Runnable release) {}

    private static final class Mailbox {
        Frame frame;

        synchronized void replace(Frame next) {
            if (frame != null)
                frame.release.run();
            frame = next;
        }
    }

    private static final class NGWebView extends NGNode {
        private final Mailbox mailbox;
        private float width, height;

        NGWebView(Mailbox mailbox) {
            this.mailbox = mailbox;
        }

        void update(float w, float h) {
            width = w;
            height = h;
            visualsChanged();
        }

        @Override
        protected boolean hasOverlappingContents() {
            return false;
        }

        @Override
        protected void renderContent(Graphics g) {
            synchronized (mailbox) {
                Frame f = mailbox.frame;
                if (f == null)
                    return;
                var factory = g.getResourceFactory();
                if (factory instanceof PureGPUResourceFactory gpu && NativeViewHost.isD3D11()) {
                    Texture texture = null;
                    try {
                        texture = gpu.importDXGI(f.handle.getAsLong(), f.width, f.height);
                    } catch (IllegalStateException unavailable) {
                        // A different adapter may own the capture device.
                        System.getLogger("javafx.graphics").log(System.Logger.Level.DEBUG, "DXGI import", unavailable);
                    }
                    if (texture != null) {
                        if (Boolean.getBoolean("prism.verbose"))
                            System.err.println("WebView imported DXGI texture");
                        try {
                            g.drawTexture(texture, 0, 0, width, height, 0, 0, f.width, f.height);
                            gpu.finishExternalDraw();
                        } finally {
                            texture.unlock();
                            texture.dispose();
                        }
                        return;
                    }
                }
                var image = Image.fromByteBgraPreData(f.pixels.get(), f.width, f.height);
                var texture = factory.getCachedTexture(image, Texture.WrapMode.CLAMP_TO_EDGE);
                try {
                    g.drawTexture(texture, 0, 0, width, height, 0, 0, f.width, f.height);
                } finally {
                    texture.unlock();
                }
            }
        }
    }

    private final Mailbox mailbox = new Mailbox();
    private float width, height;

    public SharedTextureView() {
        Helper.init(this);
    }

    @Override
    public void resize(double w, double h) {
        width = (float) w;
        height = (float) h;
        NodeHelper.geomChanged(this);
        NodeHelper.markDirty(this, DirtyBits.NODE_GEOMETRY);
    }

    public void submit(int w, int h, LongSupplier handle, Supplier<ByteBuffer> pixels, Runnable release) {
        mailbox.replace(new Frame(w, h, handle, pixels, release));
        NodeHelper.markDirty(this, DirtyBits.NODE_CONTENTS);
    }

    public void clear() {
        mailbox.replace(null);
        NodeHelper.markDirty(this, DirtyBits.NODE_CONTENTS);
    }
}
