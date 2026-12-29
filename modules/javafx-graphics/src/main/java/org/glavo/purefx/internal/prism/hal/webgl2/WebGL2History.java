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
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.function.Predicate;

/// Prism may keep a Canvas or cached Node in an offscreen target across repaints.
/// Retain a bounded command history for these targets without GPU round trips.
final class WebGL2History {
    private static final int LIMIT = 16 * 1024 * 1024;
    private static final int TRIM_TARGET = LIMIT * 3 / 4;
    private static final int[] NO_DEPENDENCIES = {};
    private final ArrayDeque<Entry> entries = new ArrayDeque<>();
    private final LinkedHashMap<Integer, byte[]> retired = new LinkedHashMap<>();
    private final HashSet<Integer> sampled = new HashSet<>();
    private final HashMap<Integer, HashMap<Integer, byte[]>> pending = new HashMap<>();
    private int bytes;

    private record Entry(int target, int[] dependencies, byte[] packet, byte[] previous) {
        int size() {
            return packet.length + (previous == null ? 0 : previous.length);
        }

        boolean uses(int id) {
            for (int dependency : dependencies)
                if (dependency == id)
                    return true;
            return false;
        }
    }

    void remember(int target, WebGL2Batch batch, int... dependencies) {
        for (int id : dependencies) {
            if (id != 0) {
                sampled.add(id);
                pending.remove(id);
            }
        }
        append(new Entry(target, dependencies, batch.toByteArray(), null));
    }

    boolean tracksUpload(int id, int length) {
        if (!sampled.contains(id))
            return false;
        if (length > LIMIT / 2) {
            remove(entry -> entry.target == id || entry.uses(id));
            return false;
        }
        return true;
    }

    // Repeated writes between two retained draws only need the first and last tile.
    byte[] tile(WebGL2Texture texture, int x, int y, int w, int h) {
        int id = texture.id;
        if (!sampled.contains(id))
            return null;
        var tiles = pending.computeIfAbsent(id, _ -> new HashMap<>());
        int key = y * texture.width() + x;
        var packet = tiles.get(key);
        if (packet == null) {
            var previous = texture.region(x, y, w, h);
            packet = previous.clone();
            tiles.put(key, packet);
            append(new Entry(id, NO_DEPENDENCIES, packet, previous));
        }
        return packet;
    }

    private void append(Entry entry) {
        entries.addLast(entry);
        bytes += entry.size();
        trim();
    }

    void clear(int target) {
        remove(entry -> entry.target == target);
    }

    // A later draw can replace a uniform buffer or discard a sampled image.
    // Keep its definition under the original ID only for the duration of replay.
    void release(WebGL2Resource resource) {
        int id = resource.id;
        if (!sampled.contains(id)) {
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
        while (bytes > TRIM_TARGET && !entries.isEmpty()) {
            var oldest = entries.removeFirst();
            pending.remove(oldest.target);
            bytes -= oldest.size();
        }
        prune();
    }

    private void remove(Predicate<Entry> filter) {
        if (entries.removeIf(entry -> {
            if (!filter.test(entry))
                return false;
            pending.remove(entry.target);
            bytes -= entry.size();
            return true;
        }))
            prune();
    }

    private void prune() {
        if (!retired.isEmpty())
            pruneRetired();

        // Only changes following a retained read need to be undone on replay.
        sampled.clear();
        entries.removeIf(entry -> {
            if (entry.previous != null && !sampled.contains(entry.target)) {
                pending.remove(entry.target);
                bytes -= entry.size();
                return true;
            }
            for (int id : entry.dependencies)
                if (id != 0)
                    sampled.add(id);
            return false;
        });
    }

    // A retired target only needs the draws preceding its last retained use.
    private void pruneRetired() {
        var needed = new HashSet<Integer>();
        var iterator = entries.descendingIterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (entry.previous == null && retired.containsKey(entry.target) && !needed.contains(entry.target)) {
                bytes -= entry.size();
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
        // Definitions contain the latest pixels. Undo overlapping uploads in reverse
        // order, then replay each update between the draws that sampled the texture.
        var iterator = entries.descendingIterator();
        while (iterator.hasNext()) {
            var previous = iterator.next().previous;
            if (previous != null)
                out.write(previous, 1, previous.length - 1);
        }
        for (var entry : entries)
            out.write(entry.packet, 1, entry.packet.length - 1);
        for (int id : retired.keySet())
            out.command(WebGL2Batch.DELETE, id);
        return !entries.isEmpty();
    }

    void reset() {
        entries.clear();
        retired.clear();
        sampled.clear();
        pending.clear();
        bytes = 0;
    }
}
