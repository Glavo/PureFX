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

package org.glavo.purefx.internal.font;

import java.lang.foreign.MemorySegment;
import java.util.HashSet;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.purefx.internal.font.internal.Bytes.*;

/// Borrowed SFNT or TTC storage. Keep the backing bytes alive and unchanged.
/// Concurrent readers require a shared segment.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontCollection {
    /// Read-only view including all TTC faces and shared tables.
    private final MemorySegment data;

    /// Number of offset tables.
    private final int count;

    /// True for a TTC even when it contains only one face.
    private final boolean collection;
    private final java.util.List<MemorySegment> resources;

    /// Validates each directory, including those of unselected faces.
    private FontCollection(MemorySegment source) {
        data = source.asReadOnly();
        collection = word(data, 0) == 0x74746366;
        resources = switch (word(data, 0)) {
            case 0x74746366, 0x10000, 0x74727565, 0x4F54544F -> java.util.List.of();
            default -> org.glavo.purefx.internal.font.internal.DfontDecoder.decode(data);
        };
        if (collection) {
            int version = word(data, 4);
            if (version != 0x10000 && version != 0x20000)
                throw new UnsupportedFontException("Unknown TTC version");
            count = word(data, 8);
            require(count > 0 && count <= 65535);
            long end = 12 + 4L * count;
            range(data, 0, end);
            if (version == 0x20000) {
                range(data, end, 12);
                range(data, u32(data, end + 8), u32(data, end + 4));
            }
        } else {
            count = Math.max(1, resources.size());
        }
        var seen = collection ? new HashSet<Long>() : null;
        for (int i = 0; i < count; i++) {
            MemorySegment data = data(i);
            long p = directory(i);
            if (seen != null && !seen.add(p))
                continue;
            int version = word(data, p);
            if (version != 0x10000 && version != 0x74727565 && version != 0x4F54544F) {
                throw new CorruptFontException("Invalid SFNT signature");
            }
            int n = u16(data, p + 4);
            require(n > 0 && n <= 4096);
            range(data, p, 12 + 16L * n);
            for (int j = 0; j < n; j++) {
                long record = p + 12 + 16L * j;
                range(data, u32(data, record + 8), u32(data, record + 12));
            }
        }
    }

    /// Validates container offsets without copying table bytes.
    public static FontCollection parse(MemorySegment data) {
        return new FontCollection(switch (word(data, 0)) {
            case 0x774f4646 -> org.glavo.purefx.internal.font.internal.WOFF1Decoder.decode(data);
            case 0x774f4632 -> org.glavo.purefx.internal.font.internal.WOFF2Decoder.decode(data);
            default -> data;
        });
    }

    /// Number of faces in directory order.
    public int faceCount() {
        return count;
    }

    /// TTC offsets are relative to the beginning of the file.
    long directory(int i) {
        return collection ? u32(data, 12 + 4L * i) : 0;
    }

    /// Opens a lightweight view of the selected face.
    public FontFace face(int index) {
        Objects.checkIndex(index, count);
        return new FontFace(data(index), directory(index), index);
    }

    /// Decoded SFNT or TTC storage for directory scans.
    MemorySegment data(int i) {
        return resources.isEmpty() ? data : resources.get(i);
    }
}
