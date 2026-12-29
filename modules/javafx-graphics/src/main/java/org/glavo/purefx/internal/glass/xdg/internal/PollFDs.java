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

import org.glavo.purefx.spi.UnixABIProvider.PollFD;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_SHORT;

/// A native pollfd array scoped to one event loop or clipboard transfer.
public final class PollFDs {
    private final PollFD layout;
    private final MemorySegment data;

    public PollFDs(Arena arena, PollFD layout, int count) {
        this.layout = layout;
        data = arena.allocate((long) layout.size() * count, layout.alignment());
    }

    public void set(int index, int fd, int events) {
        data.set(JAVA_INT, (long) index * layout.size() + layout.fd(), fd);
        events(index, events);
    }

    public void events(int index, int mask) {
        data.set(JAVA_SHORT, (long) index * layout.size() + layout.events(), (short) mask);
    }

    public int revents(int index) {
        return Short.toUnsignedInt(data.get(JAVA_SHORT, (long) index * layout.size() + layout.revents()));
    }

    public MemorySegment data() {
        return data;
    }

    int count() {
        return (int) (data.byteSize() / layout.size());
    }
}
