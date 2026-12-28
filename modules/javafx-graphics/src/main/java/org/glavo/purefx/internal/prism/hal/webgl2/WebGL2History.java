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

package org.glavo.purefx.internal.prism.hal.webgl2;

import java.util.ArrayDeque;
import java.util.function.Predicate;

/// Prism may keep a Canvas or cached Node in an offscreen target across repaints.
/// Retain a bounded command history for these targets without GPU round trips.
final class WebGL2History {
    private static final int LIMIT = 16 * 1024 * 1024;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private int bytes;

    private record Entry(int target, int[] dependencies, byte[] packet) {
        boolean uses(int id) {
            if (target == id)
                return true;
            for (int dependency : dependencies)
                if (dependency == id)
                    return true;
            return false;
        }
    }

    void remember(int target, WebGL2Batch batch, int... dependencies) {
        var entry = new Entry(target, dependencies, batch.toByteArray());
        entries.addLast(entry);
        bytes += entry.packet.length;
        while (bytes > LIMIT)
            bytes -= entries.removeFirst().packet.length;
    }

    void clear(int target) {
        remove(entry -> entry.target == target);
    }

    void release(int id) {
        remove(entry -> entry.uses(id));
    }

    private void remove(Predicate<Entry> filter) {
        entries.removeIf(entry -> {
            if (!filter.test(entry))
                return false;
            bytes -= entry.packet.length;
            return true;
        });
    }

    boolean replay(WebGL2Batch out) {
        for (var entry : entries)
            out.write(entry.packet, 1, entry.packet.length - 1);
        return !entries.isEmpty();
    }

    void reset() {
        entries.clear();
        bytes = 0;
    }
}
