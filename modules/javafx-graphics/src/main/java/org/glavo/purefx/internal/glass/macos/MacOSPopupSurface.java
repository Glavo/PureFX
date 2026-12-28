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

package org.glavo.purefx.internal.glass.macos;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.macos.internal.*;
import java.lang.foreign.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.*;

/// Nonactivating floating child panel.
@NotNullByDefault
final class MacOSPopupSurface extends MacOSSurface implements PopupSurface {
    /// Coordinate origin and lifetime owner.
    final MacOSWindowSurface owner;

    /// Current placement request.
    private PopupAnchor anchor;

    /// Orders above the owner without taking key status.
    MacOSPopupSurface(MacOSWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host, size, 128L, true);
        this.owner = owner;
        try {
            reposition(anchor, size);
            msg("vpl", owner.window, "addChildWindow:ordered:", window, 1L);
            send(window, "orderFront:", NULL);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Current placement.
    @Override
    public PopupAnchor anchor() {
        return anchor;
    }

    /// Recomputes against the current screen work area.
    @Override
    public void reposition(PopupAnchor value, Size size) {
        anchor = value;
        try (var a = Arena.ofConfined()) {
            var screen = ptr(owner.window, "screen");
            if (screen.address() == 0)
                screen = ptr(cls("NSScreen"), "mainScreen");
            var work = rect((MemorySegment) msg("R", screen, "visibleFrame", a));
            var bounds = rect((MemorySegment) msg("R", owner.view, "bounds", a));
            var r = MacOSPopupPositioner.position(value, size, rect(owner.screen(a, bounds)), work);
            msg("vRb", window, "setFrame:display:", box(a, r.x(), r.y(), r.width(), r.height()), (byte) 1);
        }
    }

    /// Removes the panel relationship before either window is destroyed.
    @Override
    public void close() {
        if (lifecycleState() != SurfaceLifecycleState.CLOSED)
            send(owner.window, "removeChildWindow:", window);
        super.close();
    }
}
