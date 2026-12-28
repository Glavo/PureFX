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

import org.jetbrains.annotations.*;
import static org.glavo.purefx.internal.font.internal.Bytes.*;

import org.glavo.purefx.internal.font.CorruptFontException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import static org.glavo.purefx.internal.font.TableTag.*;
import java.util.*;
import java.util.zip.*;

/// Validates the complete WOFF directory before expanding any table.
@NotNullByDefault
public final class WOFF1Decoder {
    private WOFF1Decoder() {}

    /// Returns a standalone SFNT, rejecting overlapping payloads and inconsistent sizes.
    public static MemorySegment decode(MemorySegment data) {
        require(word(data, 0) == 0x774f4646);
        int count = u16(data, 12), directory = 44 + 20 * count;
        long length = u32(data, 8), size = u32(data, 16);
        require(count > 0 && count <= 4096 && u16(data, 14) == 0 && size <= SFNT.LIMIT);
        require(length >= directory && length <= data.byteSize());
        long total = 12L + 16 * count;
        var spans = new TreeMap<Long, Long>();
        for (int p = 44; p < directory; p += 20) {
            long start = u32(data, p + 4), compressed = u32(data, p + 8);
            int original = word(data, p + 12);
            require(start >= directory && start % 4 == 0 && compressed <= original && start + compressed <= length);
            if (compressed != 0)
                require(spans.put(start, start + compressed) == null);
            total += SFNT.padded(original);
        }
        require(total == size);
        long previous = directory;
        for (var span : spans.entrySet()) {
            require(previous <= span.getKey());
            previous = span.getValue();
        }
        SFNT.validateTrailer(data, 24, previous, length);
        var tables = new LinkedHashMap<Integer, byte[]>();
        try (var inflater = new Inflater()) {
            for (int p = 44; p < directory; p += 20) {
                int compressed = word(data, p + 8);
                byte[] table = new byte[word(data, p + 12)];
                var input = data.asSlice(u32(data, p + 4), compressed);
                if (compressed == table.length)
                    MemorySegment.ofArray(table).copyFrom(input);
                else {
                    inflater.reset();
                    inflater.setInput(input.asByteBuffer());
                    int off = 0;
                    while (off < table.length && !inflater.finished()) {
                        int n = inflater.inflate(table, off, table.length - off);
                        if (n == 0)
                            break;
                        off += n;
                    }
                    // Consume the trailing Adler-32 checksum when the exact output fill did not finish in the same call.
                    if (off == table.length && !inflater.finished()) {
                        byte[] probe = new byte[1];
                        require(inflater.inflate(probe) == 0 && inflater.finished());
                    }
                    require(off == table.length && inflater.finished() && inflater.getRemaining() == 0);
                }
                require(tables.put(word(data, p), table) == null);
            }
        } catch (DataFormatException ex) {
            throw new CorruptFontException("Invalid WOFF zlib stream");
        }
        if (tables.containsKey(GLYF.value())) {
            require(tables.containsKey(LOCA.value()) && tables.containsKey(HEAD.value())
                    && tables.containsKey(MAXP.value()));
            int format = u16(MemorySegment.ofArray(tables.get(HEAD.value())), 50);
            int glyphs = u16(MemorySegment.ofArray(tables.get(MAXP.value())), 4);
            GlyphData.validate(ByteBuffer.wrap(tables.get(GLYF.value())), ByteBuffer.wrap(tables.get(LOCA.value())),
                    format, glyphs);
        }
        return MemorySegment.ofArray(SFNT.write(0, List.of(new SFNT.Face(word(data, 4), tables))));
    }
}
