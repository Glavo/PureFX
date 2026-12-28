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

package org.glavo.purefx.internal.font.internal;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;

import static org.glavo.purefx.internal.font.internal.Bytes.*;

/// Extracts the individual sfnt resources from a classic Mac resource fork.
public final class DfontDecoder {
    private DfontDecoder() {}

    public static List<MemorySegment> decode(MemorySegment file) {
        MemorySegment data = slice(file, u32(file, 0), u32(file, 8));
        MemorySegment map = slice(file, u32(file, 4), u32(file, 12));
        int types = u16(map, 24);
        int count = u16(map, types) + 1;
        range(map, types + 2, count * 8L);
        for (int i = 0; i < count; i++) {
            int type = types + 2 + i * 8;
            if (word(map, type) != 0x73666e74)
                continue;
            int faces = u16(map, type + 4) + 1;
            int references = types + u16(map, type + 6);
            range(map, references, faces * 12L);
            var result = new ArrayList<MemorySegment>(faces);
            for (int index = 0; index < faces; index++) {
                int offset = u24(map, references + index * 12 + 5);
                result.add(slice(data, offset + 4, u32(data, offset)));
            }
            return result;
        }
        throw new org.glavo.purefx.internal.font.CorruptFontException("Missing sfnt resource");
    }
}
