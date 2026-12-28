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

import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;

/// A hover advertises formats without asking the source to transfer bytes.
public final class XDGDropFormats {
    private XDGDropFormats() {}

    public static DataTransfer preview(boolean plain, boolean uris) {
        var contents = DataTransfer.builder();
        if (plain)
            contents.putText("");
        if (uris)
            contents.putBytes(DataTransfer.TEXT_URI_LIST, new byte[0]);
        return contents.build();
    }

    /// Wayland offers COPY and MOVE. The protocol bit 4 means ASK, not LINK.
    public static int waylandActions(int actions) {
        return actions & 3;
    }

    public static int preferredAction(int actions, int modifiers) {
        int preferred = (modifiers & 3) == 3 ? 4 : (modifiers & 1) != 0 ? 2 : 1;
        return (actions & preferred) != 0 ? preferred : Integer.lowestOneBit(actions & 7);
    }
}
