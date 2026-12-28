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

import com.sun.javafx.stage.WindowHelper;
import com.sun.javafx.tk.quantum.WindowStage;
import com.sun.prism.GraphicsPipeline;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import org.glavo.purefx.internal.glass.PureGlassWindow;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.spi.nativeview.*;
import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.gpu.D3D11Pipeline;

/// Application-thread access to an owned child slot and borrowed window handles.
public final class NativeViewHost implements AutoCloseable {
    private final PureGlassWindow window;
    private final NativeViewHandle slot;
    private NativeViewPlacement last;

    public static String platform() {
        return PureGlassWindow.platformName().toLowerCase(java.util.Locale.ROOT);
    }

    public static boolean isD3D11() {
        return GraphicsPipeline.getPipeline() instanceof D3D11Pipeline;
    }

    private static PureGlassWindow window(Node node) {
        var peer = WindowHelper.getPeer(node.getScene().getWindow());
        if (peer instanceof WindowStage stage && stage.getPlatformWindow() instanceof PureGlassWindow window) {
            return window;
        }
        throw new UnsupportedOperationException("No native parent window");
    }

    public static long parentHandle(Node node) {
        return window(node).nativeSurface().nativeHandle();
    }

    public NativeViewHost(Node node, String label, boolean transparent) {
        window = window(node);
        var capability = window.nativeViewHost();
        if (capability == null)
            throw new UnsupportedOperationException("Native child views unavailable");
        slot = capability.createNativeViewSlot(new NativeViewSlotConfig(label, transparent));
    }

    public long nativeHandle() {
        return slot.queryCapability(NativeHandleCapability.class).nativeHandle();
    }

    private static IntRect pixels(Bounds bounds, float scale) {
        int x = (int) Math.floor(bounds.getMinX() * scale);
        int y = (int) Math.floor(bounds.getMinY() * scale);
        return new IntRect(x, y, Math.max(0, (int) Math.ceil(bounds.getMaxX() * scale) - x),
                Math.max(0, (int) Math.ceil(bounds.getMaxY() * scale) - y));
    }

    public void sync(Node node) {
        var scene = node.getScene();
        float scale = (float) scene.getWindow().getOutputScaleX();
        var bounds = pixels(node.localToScene(node.getLayoutBounds()), scale);
        var clip = bounds.intersect(new IntRect(0, 0, (int) Math.ceil(scene.getWidth() * scale),
                (int) Math.ceil(scene.getHeight() * scale)));
        boolean visible = true;
        for (Node n = node; n != null; n = n.getParent()) {
            visible &= n.isVisible() && n.getOpacity() > 0;
            if (n.getClip() != null) {
                clip = clip.intersect(pixels(n.localToScene(n.getClip().getBoundsInParent()), scale));
            }
        }
        var placement = new NativeViewPlacement(bounds, clip, scale, visible && !clip.isEmpty(), !window.isEnabled());
        if (!placement.equals(last)) {
            slot.updatePlacement(placement);
            last = placement;
        }
    }

    @Override
    public void close() {
        slot.close();
    }
}
