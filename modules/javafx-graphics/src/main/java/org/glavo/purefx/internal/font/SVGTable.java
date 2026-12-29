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

import org.jetbrains.annotations.*;
import java.io.*;
import java.lang.foreign.*;
import java.util.zip.GZIPInputStream;
import org.glavo.purefx.internal.font.color.SVGGlyphDocument;
import org.glavo.purefx.internal.svg.SVGDocument;
import org.glavo.purefx.internal.svg.SVGParseOptions;
import static org.glavo.purefx.internal.font.internal.Bytes.*;

/// Validated, sorted SVG document ranges with lazy bounded decompression.
@NotNullByDefault
final class SVGTable {
    /// Maximum encoded or decoded document size.
    private static final int LIMIT = 16 * 1024 * 1024;

    /// Borrowed document list, including its relative payloads.
    private final MemorySegment list;

    /// Number of non-overlapping glyph ranges.
    private final int count;

    /// The last document is commonly shared by consecutive glyphs.
    private volatile @Nullable SVGGlyphDocument recent;

    /// Bounded LRU of parsed XML glyph indices keyed by document startGlyphID.
    private final java.util.LinkedHashMap<Integer, SVGDocument.OpenTypeGlyphs> indexCache =
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<Integer, SVGDocument.OpenTypeGlyphs> eldest) {
                    return size() > 8;
                }
            };

    /// Bounded LRU of compiled SVG glyph documents keyed by glyph ID.
    private final java.util.LinkedHashMap<Integer, SVGDocument> artworkCache =
            new java.util.LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<Integer, SVGDocument> eldest) {
                    return size() > 64;
                }
            };

    /// Retains bounded LRU caches of parsed XML indices and compiled glyphs across strikes and palettes.
    synchronized @Nullable SVGDocument artwork(int glyph) {
        var cached = artworkCache.get(glyph);
        if (cached != null)
            return cached;
        var document = find(glyph);
        if (document == null)
            return null;
        int key = document.startGlyphID();
        var index = indexCache.get(key);
        if (index == null) {
            index = new SVGDocument.OpenTypeGlyphs(document.xmlUtf8(), SVGParseOptions.DEFAULT);
            indexCache.put(key, index);
        }
        var doc = index.glyph(glyph);
        if (doc != null)
            artworkCache.put(glyph, doc);
        return doc;
    }

    /// Validates all directory offsets before admitting lookups.
    SVGTable(MemorySegment data, int glyphs) {
        long p = u32(data, 2);
        require(u16(data, 0) == 0 && u32(data, 6) == 0 && p >= 10);
        list = slice(data, p, data.byteSize() - p);
        count = u16(list, 0);
        int header = 2 + 12 * count, previous = -1;
        range(list, 0, header);
        for (int i = 2; i < header; i += 12) {
            int first = u16(list, i), last = u16(list, i + 2);
            long start = u32(list, i + 4), size = u32(list, i + 8);
            require(first > previous && first <= last && last < glyphs && start >= header && size > 0 && size <= LIMIT);
            range(list, start, size);
            previous = last;
        }
    }

    /// Locates the record containing a glyph or returns -1.
    private int record(int glyph) {
        int lo = 0, hi = count;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1, p = 2 + mid * 12;
            if (glyph < u16(list, p))
                hi = mid;
            else if (glyph > u16(list, p + 2))
                lo = mid + 1;
            else
                return p;
        }
        return -1;
    }

    /// Checks membership without touching document contents.
    boolean hasGlyph(int glyph) {
        return record(glyph) >= 0;
    }

    /// Inflates at most one byte beyond the limit to distinguish an exact fit.
    @Nullable
    SVGGlyphDocument find(int glyph) {
        @Nullable
        var last = recent;
        if (last != null && glyph >= last.startGlyphID() && glyph <= last.endGlyphID())
            return last;
        int p = record(glyph);
        if (p < 0)
            return null;
        byte[] bytes = slice(list, u32(list, p + 4), u32(list, p + 8)).toArray(ValueLayout.JAVA_BYTE);
        if (bytes.length >= 2 && bytes[0] == 31 && bytes[1] == (byte) 139) {
            try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                bytes = gzip.readNBytes(LIMIT + 1);
                require(bytes.length <= LIMIT);
            } catch (IOException ex) {
                throw new CorruptFontException("Invalid compressed SVG glyph document");
            }
        }
        return recent = new SVGGlyphDocument(u16(list, p), u16(list, p + 2), bytes);
    }
}
