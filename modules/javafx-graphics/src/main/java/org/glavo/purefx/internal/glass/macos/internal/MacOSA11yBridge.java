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

package org.glavo.purefx.internal.glass.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.a11y.*;
import java.util.List;

/// A semantic projection exists only after an accessibility query.
@NotNullByDefault
public final class MacOSA11yBridge implements AccessibilityCapability, AutoCloseable {
    /// Mounted handler, independent of native demand.
    private @Nullable AccessibilityBridgeHandler handler;

    /// Active projection subscription.
    private boolean active;

    /// Platform notification hook.
    private final Runnable changed;

    /// Installs the event sink without attaching.
    public MacOSA11yBridge(Runnable changed) {
        this.changed = changed;
    }

    /// Detaches the prior handler.
    @Override
    public void setHandler(@Nullable AccessibilityBridgeHandler next) {
        if (handler == next)
            return;
        @Nullable
        var previous = handler;
        handler = next;
        boolean detach = active;
        active = false;
        if (detach && previous != null)
            previous.onClientDetached();
    }

    /// Called by native child or hit-test queries only.
    public @Nullable AccessibilityBridgeHandler query() {
        if (!active && handler != null) {
            active = true;
            handler.onClientAttached();
        }
        return handler;
    }

    /// Resolves an indexed item, including unrealized rows.
    public @Nullable A11yNodeSnapshot child(long id, int index) {
        if (!active || handler == null || index < 0)
            return null;
        @Nullable
        var item = handler.virtualItem(id, index);
        if (item != null)
            return item;
        @Nullable
        var node = handler.node(id);
        if (node != null && index < node.childIDs().size())
            return handler.node(node.childIDs().get(index));
        return handler.realizeVirtualItem(id, index) ? handler.virtualItem(id, index) : null;
    }

    /// Reports tree updates only to active clients.
    @Override
    public void notifyTreeUpdated(long version, @Unmodifiable List<Long> ids, @Nullable Long focus) {
        if (active)
            changed.run();
    }

    /// Drops the projection subscription.
    @Override
    public void close() {
        setHandler(null);
    }
}
