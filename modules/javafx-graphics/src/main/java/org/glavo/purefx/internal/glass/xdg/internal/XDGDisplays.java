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

package org.glavo.purefx.internal.glass.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import java.util.*;

/// Publishes complete monitor descriptions on the platform thread.
@NotNullByDefault
public final class XDGDisplays implements DisplayTopologyCapability {
    /// Most recent complete output set.
    private @Unmodifiable List<DisplayInfo> snapshot = List.of();

    /// Platform-thread observer.
    private @Nullable Runnable listener;

    /// Replaces the complete snapshot, designating the output containing the origin as primary.
    public void update(Collection<DisplayInfo> outputs) {
        @Nullable
        var main = outputs.stream().filter(DisplayInfo::primary).findFirst()
                .or(() -> outputs.stream().filter(d -> d.logicalBounds().contains(0, 0)).findFirst())
                .orElseGet(() -> outputs.isEmpty() ? null : outputs.iterator().next());
        @Unmodifiable
        List<DisplayInfo> next = outputs.stream().map(d -> new DisplayInfo(d.displayID(), d.name(), d == main,
                d.logicalBounds(), d.logicalWorkArea(), d.physicalBounds(), d.scaleFactor())).toList();
        if (snapshot.equals(next))
            return;
        snapshot = next;
        if (listener != null)
            listener.run();
    }

    /// Attached monitors.
    @Override
    public @Unmodifiable List<DisplayInfo> displays() {
        return snapshot;
    }

    /// Replaces the observer.
    @Override
    public void setListener(@Nullable Runnable listener) {
        this.listener = listener;
    }
}
