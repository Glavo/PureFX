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

package org.glavo.purefx.internal.glass.sdl;

import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.PopupAnchor;
import org.glavo.purefx.internal.glass.spi.surface.PopupSurface;

final class SDLPopup extends SDLWindow implements PopupSurface {
    private final SDLWindow owner;
    private PopupAnchor anchor;

    SDLPopup(SDLWindow owner, PopupAnchor anchor, Size size) {
        super(owner.host, new WindowDescriptor("", size, false, false), owner, x(anchor), y(anchor));
        this.owner = owner;
        this.anchor = anchor;
        try {
            setVisible(true);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    private static int x(PopupAnchor anchor) {
        return Math.round(anchor.anchorRectLogical().x() + anchor.offsetLogical().x());
    }

    private static int y(PopupAnchor anchor) {
        return Math.round(anchor.anchorRectLogical().maxY() + anchor.offsetLogical().y());
    }

    @Override
    public PopupAnchor anchor() {
        return anchor;
    }

    @Override
    public void reposition(PopupAnchor anchor, Size size) {
        this.anchor = anchor;
        var parent = owner.screenBounds();
        setScreenBounds(new Rect(parent.x() + x(anchor), parent.y() + y(anchor), size.width(), size.height()));
    }
}
