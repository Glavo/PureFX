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

package org.glavo.purefx.internal.glass.xdg.internal.xcb;

import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.xdg.internal.XDGPopupPositioner;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.Arena;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Override-redirect popup positioned in root coordinates.
@NotNullByDefault
final class XCBPopupSurface extends XCBSurface implements PopupSurface {
    /// Logical anchor owner.
    final XCBWindowSurface owner;

    /// Last requested placement.
    private PopupAnchor anchor;

    /// Places the popup before mapping.
    XCBPopupSurface(XCBWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host, size, true);
        this.owner = owner;
        this.anchor = anchor;
        api.words(id, "WM_TRANSIENT_FOR", 33, owner.id);
        reposition(anchor, size);
        api.request("map_window", id);
        api.request("flush");
    }

    /// Current anchor in owner coordinates.
    @Override
    public PopupAnchor anchor() {
        return anchor;
    }

    /// Applies flip and slide policy in root coordinates, then clamps to screen bounds.
    @Override
    public void reposition(PopupAnchor anchor, Size size) {
        this.anchor = anchor;
        int origin = api.translate(owner.id, api.root, 0, 0);
        float ox = (origin >> 16) / host.scale;
        float oy = ((short) origin) / host.scale;
        var box = anchor.anchorRectLogical();
        var rootAnchor = new PopupAnchor(
                new org.glavo.purefx.internal.glass.base.geometry.Rect(box.x() + ox, box.y() + oy, box.width(),
                        box.height()),
                anchor.offsetLogical(), anchor.flipRule());
        int screenW = XCBAPI.u16(api.screen, 20);
        int screenH = XCBAPI.u16(api.screen, 22);
        var rect = XDGPopupPositioner.position(rootAnchor, size, new Size(screenW / host.scale, screenH / host.scale));
        updateMetrics(rect.size(), host.scale);
        var extent = metrics().physicalSize();
        int x = Math.clamp(Math.round(rect.x() * host.scale), 0, Math.max(0, screenW - extent.width()));
        int y = Math.clamp(Math.round(rect.y() * host.scale), 0, Math.max(0, screenH - extent.height()));
        try (var a = Arena.ofConfined()) {
            api.request("configure_window", id, 15, a.allocateFrom(JAVA_INT, x, y, extent.width(), extent.height()));
        }
        api.request("flush");
    }
}
