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
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.macos.internal.MacOSDisplayMapper;
import java.lang.foreign.*;
import java.util.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.*;

/// Main-thread NSScreen snapshots in menu-bar display coordinates.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSDisplays implements DisplayTopologyCapability {
    /// Connected displays.
    private @Unmodifiable List<DisplayInfo> screens = List.of();

    /// Topology observer.
    private @Nullable Runnable listener;

    /// Reads a native frame in points.
    static Rect rect(MemorySegment object, String selector, Arena a) {
        var r = (MemorySegment) msg("R", object, selector, a);
        return new Rect((float) at(r, 0), (float) at(r, 1), (float) at(r, 2), (float) at(r, 3));
    }

    /// Rebuilds the snapshot after screen changes.
    void refresh() {
        try (var scope = pool(); var a = Arena.ofConfined()) {
            var list = ptr(cls("NSScreen"), "screens");
            var next = new ArrayList<DisplayInfo>();
            float height = 0;
            for (long i = 0; i < number(list, "count"); i++) {
                var screen = (MemorySegment) msg("pl", list, "objectAtIndex:", i);
                var frame = rect(screen, "frame", a);
                if (i == 0)
                    height = frame.height();
                var mapper = new MacOSDisplayMapper(height);
                float scale = (float) (double) msg("d", screen, "backingScaleFactor");
                long id = number(ptr(ptr(screen, "deviceDescription"), "objectForKey:", str("NSScreenNumber")),
                        "unsignedIntegerValue");
                var name = responds(screen, "localizedName") ? text(ptr(screen, "localizedName")) : "Display " + id;
                next.add(new DisplayInfo(id, name, i == 0, mapper.flip(frame),
                        mapper.flip(rect(screen, "visibleFrame", a)), mapper.physical(frame, scale), scale));
            }
            if (screens.equals(next))
                return;
            screens = List.copyOf(next);
            if (listener != null)
                listener.run();
        }
    }

    /// Current AppKit coordinate transform.
    MacOSDisplayMapper mapper() {
        var list = displays();
        return new MacOSDisplayMapper(list.isEmpty() ? 0f : list.getFirst().logicalBounds().height());
    }

    /// Current display list.
    @Override
    public @Unmodifiable List<DisplayInfo> displays() {
        if (screens.isEmpty())
            refresh();
        return screens;
    }

    /// Replaces the observer.
    @Override
    public void setListener(@Nullable Runnable listener) {
        this.listener = listener;
    }
}
