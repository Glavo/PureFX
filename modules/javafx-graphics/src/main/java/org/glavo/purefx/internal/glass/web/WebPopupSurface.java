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

package org.glavo.purefx.internal.glass.web;

import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.PopupAnchor;
import org.glavo.purefx.internal.glass.spi.surface.PopupSurface;

final class WebPopupSurface extends WebWindowSurface implements PopupSurface {
    private final WebWindowSurface parent;
    private PopupAnchor anchor;

    WebPopupSurface(WebWindowSurface parent, PopupAnchor anchor, Size size) {
        super(parent.host, new WindowDescriptor("", size, false, false));
        this.parent = parent;
        setFocusable(false);
        reposition(anchor, size);
        setVisible(true);
    }

    @Override
    public PopupAnchor anchor() {
        return anchor;
    }

    @Override
    public void reposition(PopupAnchor anchor, Size size) {
        this.anchor = anchor;
        Rect owner = parent.screenBounds();
        Rect rect = anchor.anchorRectLogical();
        setScreenBounds(new Rect(owner.x() + rect.x() + anchor.offsetLogical().x(),
                owner.y() + rect.maxY() + anchor.offsetLogical().y(), size.width(), size.height()));
    }
}
