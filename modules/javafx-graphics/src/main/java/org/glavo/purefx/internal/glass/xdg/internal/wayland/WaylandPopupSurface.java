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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// Compositor-positioned transient.
@NotNullByDefault
final class WaylandPopupSurface extends WaylandSurface implements PopupSurface {
    /// Shell parent.
    final WaylandWindowSurface owner;

    /// Current placement request.
    private PopupAnchor anchor;

    /// Reposition request identity.
    private int token;

    /// Creates the anchored role and waits for its initial size.
    WaylandPopupSurface(WaylandWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host, size, owner.metrics().scaleFactor());
        this.owner = owner;
        this.anchor = anchor;
        owner.popups.addLast(this);
        try {
            reposition(anchor, size);
            visible(true);
        } catch (Throwable error) {
            close();
            throw error;
        }
    }

    // Closing animations can finish out of order. Unmap immediately but only
    // destroy the topmost xdg_popup, as required by xdg-shell.
    @Override
    void destroyShell() {
        if (owner.popups.getLast() != this) {
            host.request(surface, 1, MemorySegment.NULL, 0, 0);
            host.request(surface, 6);
            return;
        }
        while (!owner.popups.isEmpty() && owner.popups.getLast().isClosed()) {
            owner.popups.removeLast().releaseShell();
        }
    }

    private void releaseShell() {
        super.destroyShell();
    }

    /// Last requested placement.
    @Override
    public PopupAnchor anchor() {
        return anchor;
    }

    /// Uses bottom-left anchor and bottom-right gravity.
    @Override
    public void reposition(PopupAnchor next, Size size) {
        anchor = next;
        var p = host.create(host.global("xdg_wm_base"), 1, "xdg_positioner");
        var r = next.anchorRectLogical();
        host.request(p, 1, Math.max(1, Math.round(size.width())), Math.max(1, Math.round(size.height())));
        // The anchor must intersect the parent even when the popup extends beyond its edges.
        var parent = owner.metrics().logicalSize();
        int x = Math.round(r.x()), y = Math.round(r.y());
        int ax = Math.clamp(x, 0, Math.max(0, Math.round(parent.width()) - 1));
        int ay = Math.clamp(y, 0, Math.max(0, Math.round(parent.height()) - 1));
        host.request(p, 2, ax, ay + owner.decorationHeight(),
                Math.max(1, Math.round(r.width())), Math.max(1, Math.round(r.height())));
        host.request(p, 3, 6);
        host.request(p, 4, 8);
        host.request(p, 5, XDGPopupPositioner.constraints(next.flipRule()));
        host.request(p, 6, Math.round(next.offsetLogical().x()) + x - ax,
                Math.round(next.offsetLogical().y()) + y - ay);
        if (role.address() == 0) {
            role = host.create(shell, 2, "xdg_popup", owner.shell, p);
            host.listen(role, (op, a) -> {
                if (op == 0)
                    pending = new Size(WaylandHost.number(a, 2), WaylandHost.number(a, 3));
                if (op == 1)
                    host.loop.post(() -> events().onCloseRequested());
            });
            configure();
        } else if (host.version(role) >= 3)
            host.request(role, 2, p, ++token);
        else
            apply(size, metrics().scaleFactor());
        host.destroy(p, 0);
    }
}
