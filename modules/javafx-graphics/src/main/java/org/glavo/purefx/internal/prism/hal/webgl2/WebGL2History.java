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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.function.Predicate;

/// Prism may keep a Canvas or cached Node in an offscreen target across repaints.
/// Retain a bounded command history for these targets without GPU round trips.
final class WebGL2History {
    private static final int LIMIT = 16 * 1024 * 1024;
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private final LinkedHashMap<Integer, byte[]> retired = new LinkedHashMap<>();
    private int bytes;

    private record Entry(int target, int[] dependencies, byte[] packet) {
        boolean uses(int id) {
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
        trim();
    }

    void clear(int target) {
        remove(entry -> entry.target == target);
    }

    // A later draw can replace a uniform buffer or discard a sampled image.
    // Keep its definition under the original ID only for the duration of replay.
    void release(WebGL2Resource resource) {
        int id = resource.id;
        if (entries.stream().noneMatch(entry -> entry.uses(id))) {
            clear(id);
            return;
        }
        if (resource instanceof WebGL2Texture texture && texture.uploadedBytes() > LIMIT
                || resource instanceof WebGL2Buffer buffer && buffer.size > LIMIT) {
            remove(entry -> entry.target == id || entry.uses(id));
            return;
        }
        var definition = new WebGL2Batch();
        resource.define(definition);
        retired.put(id, definition.toByteArray());
        bytes += definition.size();
        trim();
    }

    private void trim() {
        if (bytes <= LIMIT)
            return;
        while (bytes > LIMIT && !entries.isEmpty())
            bytes -= entries.removeFirst().packet.length;
        prune();
    }

    private void remove(Predicate<Entry> filter) {
        if (entries.removeIf(entry -> {
            if (!filter.test(entry))
                return false;
            bytes -= entry.packet.length;
            return true;
        }))
            prune();
    }

    // Traverse dependencies in reverse execution order. A retired render target
    // only needs the commands preceding its last use by another retained draw.
    private void prune() {
        if (retired.isEmpty())
            return;
        var needed = new HashSet<Integer>();
        var iterator = entries.descendingIterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (retired.containsKey(entry.target) && !needed.contains(entry.target)) {
                bytes -= entry.packet.length;
                iterator.remove();
            } else {
                for (int id : entry.dependencies)
                    if (retired.containsKey(id))
                        needed.add(id);
            }
        }
        retired.entrySet().removeIf(entry -> {
            if (needed.contains(entry.getKey()))
                return false;
            bytes -= entry.getValue().length;
            return true;
        });
    }

    boolean replay(WebGL2Batch out) {
        for (var packet : retired.values())
            out.write(packet, 1, packet.length - 1);
        for (var entry : entries)
            out.write(entry.packet, 1, entry.packet.length - 1);
        for (int id : retired.keySet())
            out.command(WebGL2Batch.DELETE, id);
        return !entries.isEmpty();
    }

    void reset() {
        entries.clear();
        retired.clear();
        bytes = 0;
    }
}
