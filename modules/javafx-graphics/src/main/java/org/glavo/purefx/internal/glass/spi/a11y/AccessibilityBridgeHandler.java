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

package org.glavo.purefx.internal.glass.spi.a11y;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// UI-thread view of the current published semantic tree.
@SuppressWarnings("exports")
@NotNullByDefault
public interface AccessibilityBridgeHandler {
    /// Starts projection on first demand.
    void onClientAttached();

    /// Releases the subscription.
    void onClientDetached();

    /// Returns the current root if published.
    @Nullable
    A11yNodeSnapshot root();

    /// Resolves a live node.
    @Nullable
    A11yNodeSnapshot node(long id);

    /// Looks up the topmost accessible target.
    @Nullable
    A11yNodeSnapshot hitTest(float logicalX, float logicalY);

    /// Returns the focus owner if any.
    @Nullable
    Long focusedNodeID();

    /// Invokes the primary action.
    boolean invokeDefaultAction(long nodeID);

    /// Requests keyboard focus.
    boolean setFocus(long nodeID);

    /// Replaces editable text.
    boolean setTextValue(long nodeID, String text);

    /// Adjusts a numeric control.
    boolean setNumericValue(long nodeID, double value);

    /// Brings an indexed item into view.
    boolean realizeVirtualItem(long listNodeID, int index);

    /// Resolves an already realized item by its logical index.
    default @Nullable A11yNodeSnapshot virtualItem(long listNodeID, int index) {
        return null;
    }
}
