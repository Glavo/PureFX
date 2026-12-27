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

package org.glavo.purefx.internal.glass.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import java.util.List;

/// D-Bus envelope. Missing optional string fields are empty.
@NotNullByDefault
public record DbusMessage(int type, int flags, int serial, int replySerial, String sender, String destination,
                          String path, String iface, String member, String errorName,
                          @Unmodifiable List<DbusValue> body) {
    /// Method-call flag suppressing both success and error replies.
    public static final int NO_REPLY_EXPECTED = 1;

    /// Keeps the message stable across asynchronous dispatch.
    public DbusMessage {
        body = List.copyOf(body);
        if (serial == 0 || type < 1 || type > 4) throw new IllegalArgumentException("Invalid message header");
    }
}
