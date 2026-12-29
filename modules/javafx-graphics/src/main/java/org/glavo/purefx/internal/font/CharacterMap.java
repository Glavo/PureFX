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
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.purefx.internal.font.internal.Bytes.*;

/// Selects Unicode subtables once and searches their original records in place.
@NotNullByDefault
final class CharacterMap {
    /// Optional Unicode subtables by format number.
    private final @Nullable MemorySegment @Unmodifiable [] formats;

    /// Optional legacy Mac Roman format 0 subtable used only when no Unicode cmap exists.
    private final @Nullable MemorySegment legacy0;

    /// Optional legacy Mac Roman format 6 subtable used only when no Unicode cmap exists.
    private final @Nullable MemorySegment legacy6;

    /// Whether at least one Unicode base mapping subtable is present.
    private final boolean hasUnicode;

    /// Cached ASCII codepoint-to-glyph mappings (codepoints 0..127).
    private volatile char @Nullable [] asciiCache;

    /// Receiver for mapped Unicode scalar values and their glyph IDs.
    @FunctionalInterface
    interface MappingConsumer {
        void accept(int codepoint, int glyphID);
    }

    /// Prefers Windows Unicode and Unicode platform records over legacy byte mappings.
    CharacterMap(@Nullable MemorySegment cmap) {
        formats = new MemorySegment[15];
        @Nullable
        MemorySegment mac0 = null;
        @Nullable
        MemorySegment mac6 = null;
        if (cmap != null) {
            require(u16(cmap, 0) == 0);
            int records = u16(cmap, 2);
            range(cmap, 4, 8L * records);
            for (int i = 0; i < records; i++) {
                int p = 4 + i * 8;
                int platform = u16(cmap, p), encoding = u16(cmap, p + 2);
                long start = u32(cmap, p + 4);
                int format = u16(cmap, start);
                boolean unicode = platform == 0 || platform == 3 && (encoding == 1 || encoding == 10);
                boolean macRoman = platform == 1 && (format == 0 || format == 6);
                if (!unicode && !macRoman)
                    continue;
                long length = switch (format) {
                    case 0, 4, 6 -> u16(cmap, start + 2);
                    case 12 -> u32(cmap, start + 4);
                    case 14 -> u32(cmap, start + 2);
                    default -> -1;
                };
                if (length < 0)
                    continue;
                var sub = slice(cmap, start, length);
                switch (format) {
                    case 0 -> range(sub, 6, 256);
                    case 4 -> {
                        int bytes = u16(sub, 6);
                        require(bytes > 0 && bytes % 2 == 0);
                        range(sub, 16, 4L * bytes);
                    }
                    case 6 -> range(sub, 10, 2L * u16(sub, 8));
                    case 12 -> range(sub, 16, 12 * u32(sub, 12));
                    case 14 -> range(sub, 10, 11 * u32(sub, 6));
                }
                if (unicode) {
                    if (formats[format] == null)
                        formats[format] = sub;
                } else if (format == 0 && mac0 == null) {
                    mac0 = sub;
                } else if (format == 6 && mac6 == null) {
                    mac6 = sub;
                }
            }
        }
        legacy0 = mac0;
        legacy6 = mac6;
        hasUnicode = formats[0] != null || formats[4] != null || formats[6] != null || formats[12] != null;
    }

    /// Unicode scalar values exclude UTF-16 surrogates.
    private static boolean scalar(int cp) {
        return cp >= 0 && cp <= 0x10ffff && (cp < 0xd800 || cp > 0xdfff);
    }

    /// Searches full-plane groups followed by BMP and trimmed arrays.
    int glyph(int cp) {
        if (cp >= 0 && cp < 128) {
            char[] cache = asciiCache;
            if (cache == null) {
                cache = new char[128];
                for (int i = 0; i < 128; i++)
                    cache[i] = (char) lookupGlyph(i);
                asciiCache = cache;
            }
            return cache[cp];
        }
        return lookupGlyph(cp);
    }

    private int lookupGlyph(int cp) {
        if (!scalar(cp))
            return 0;
        @Nullable
        MemorySegment full = formats[12];
        if (full != null) {
            long lo = 0, hi = u32(full, 12);
            while (lo < hi) {
                long mid = (lo + hi) >>> 1, p = 16 + 12 * mid;
                long start = u32(full, p), end = u32(full, p + 4);
                require(start <= end && end <= 0x10ffff);
                if (cp < start)
                    hi = mid;
                else if (cp > end)
                    lo = mid + 1;
                else {
                    long glyph = u32(full, p + 8) + cp - start;
                    require(glyph <= 65535);
                    return (int) glyph;
                }
            }
        }
        if (cp > 65535)
            return 0;
        @Nullable
        MemorySegment bmp = formats[4];
        if (bmp != null) {
            int value = segment(bmp, cp);
            if (value != 0)
                return value;
        }
        @Nullable
        MemorySegment trimmed = formats[6];
        if (trimmed != null) {
            int i = cp - u16(trimmed, 6);
            if (i >= 0 && i < u16(trimmed, 8))
                return u16(trimmed, 10 + 2 * i);
        }
        @Nullable
        MemorySegment bytes = formats[0];
        if (bytes != null)
            return cp > 255 ? 0 : u8(bytes, 6 + cp);
        if (!hasUnicode && cp < 128) {
            if (legacy6 != null) {
                int i = cp - u16(legacy6, 6);
                if (i >= 0 && i < u16(legacy6, 8))
                    return u16(legacy6, 10 + 2 * i);
            }
            if (legacy0 != null)
                return u8(legacy0, 6 + cp);
        }
        return 0;
    }

    /// Format 4 range offsets are relative to their own words.
    private static int segment(MemorySegment t, int cp) {
        int bytes = u16(t, 6), lo = 0, hi = bytes / 2;
        while (lo < hi) {
            int i = (lo + hi) >>> 1;
            if (cp > u16(t, 14 + i * 2)) {
                lo = i + 1;
                continue;
            }
            int p = 16 + bytes + i * 2, start = u16(t, p);
            if (cp < start) {
                hi = i;
                continue;
            }
            int delta = s16(t, p + bytes), field = p + 2 * bytes, offset = u16(t, field);
            if (offset == 0)
                return (cp + delta) & 65535;
            require((offset & 1) == 0 && field + offset >= 16 + bytes * 4);
            int glyph = u16(t, field + offset + (cp - start) * 2);
            return glyph == 0 ? 0 : (glyph + delta) & 65535;
        }
        return 0;
    }

    /// Finds a 24-bit key in sorted variation records.
    private static long find(MemorySegment t, long base, long count, int stride, int key) {
        range(t, base, count * stride);
        long lo = 0, hi = count;
        while (lo < hi) {
            long mid = (lo + hi) >>> 1, p = base + mid * stride;
            int value = u24(t, p);
            if (value < key)
                lo = mid + 1;
            else if (value > key)
                hi = mid;
            else
                return p;
        }
        return -1;
    }

    /// Finds a first mapped Unicode scalar for each requested glyph ID by scanning selected cmap subtables once.
    java.util.Map<Integer, Integer> unicodeMappingsForGlyphs(java.util.Set<Integer> wanted, int glyphCount) {
        var result = new java.util.LinkedHashMap<Integer, Integer>();
        if (wanted.isEmpty())
            return result;
        @Nullable
        MemorySegment full = formats[12];
        if (full != null) {
            long groups = u32(full, 12);
            for (long i = 0; i < groups && result.size() < wanted.size(); i++) {
                long p = 16 + 12 * i;
                long start = u32(full, p), end = u32(full, p + 4);
                long startGID = u32(full, p + 8);
                require(start <= end && end <= 0x10ffff);
                for (long cp = start; cp <= end; cp++) {
                    if (!scalar((int) cp))
                        continue;
                    long gid = startGID + (cp - start);
                    if (gid > 0 && gid < glyphCount && wanted.contains((int) gid)) {
                        result.putIfAbsent((int) gid, (int) cp);
                    }
                }
            }
        }
        @Nullable
        MemorySegment bmp = formats[4];
        if (bmp != null && result.size() < wanted.size()) {
            int segBytes = u16(bmp, 6);
            int segCount = segBytes / 2;
            for (int i = 0; i < segCount && result.size() < wanted.size(); i++) {
                int end = u16(bmp, 14 + i * 2);
                int p = 16 + segBytes + i * 2;
                int start = u16(bmp, p);
                if (start == 0xffff && end == 0xffff)
                    break;
                int delta = s16(bmp, p + segBytes);
                int field = p + 2 * segBytes;
                int offset = u16(bmp, field);
                if (offset != 0)
                    require((offset & 1) == 0 && field + offset >= 16 + segBytes * 4);
                for (int cp = start; cp <= end; cp++) {
                    if (!scalar(cp))
                        continue;
                    int gid;
                    if (offset == 0) {
                        gid = (cp + delta) & 65535;
                    } else {
                        int raw = u16(bmp, field + offset + (cp - start) * 2);
                        gid = raw == 0 ? 0 : (raw + delta) & 65535;
                    }
                    if (gid > 0 && gid < glyphCount && wanted.contains(gid)) {
                        result.putIfAbsent(gid, cp);
                    }
                }
            }
        }
        @Nullable
        MemorySegment trimmed = formats[6];
        if (trimmed != null && result.size() < wanted.size()) {
            int first = u16(trimmed, 6), count = u16(trimmed, 8);
            for (int i = 0; i < count; i++) {
                int cp = first + i;
                int gid = u16(trimmed, 10 + 2 * i);
                if (scalar(cp) && gid > 0 && gid < glyphCount && wanted.contains(gid)) {
                    result.putIfAbsent(gid, cp);
                }
            }
        }
        @Nullable
        MemorySegment bytes = formats[0];
        if (bytes != null && result.size() < wanted.size()) {
            for (int cp = 0; cp < 256; cp++) {
                int gid = u8(bytes, 6 + cp);
                if (gid > 0 && gid < glyphCount && wanted.contains(gid)) {
                    result.putIfAbsent(gid, cp);
                }
            }
        }
        if (!hasUnicode && result.size() < wanted.size()) {
            if (legacy6 != null) {
                int first = u16(legacy6, 6), count = u16(legacy6, 8);
                for (int i = 0; i < count; i++) {
                    int cp = first + i;
                    int gid = u16(legacy6, 10 + 2 * i);
                    if (cp < 128 && gid > 0 && gid < glyphCount && wanted.contains(gid)) {
                        result.putIfAbsent(gid, cp);
                    }
                }
            }
            if (legacy0 != null) {
                for (int cp = 0; cp < 128; cp++) {
                    int gid = u8(legacy0, 6 + cp);
                    if (gid > 0 && gid < glyphCount && wanted.contains(gid)) {
                        result.putIfAbsent(gid, cp);
                    }
                }
            }
        }
        return result;
    }

    /// Checks whether a format 12 subtable defines a group covering cp, advancing cursor monotonically.
    private static int glyphFormat12(MemorySegment full, int cp, long groups, long[] cursor) {
        long i = cursor[0];
        while (i < groups) {
            long p = 16 + 12 * i;
            long start = u32(full, p), end = u32(full, p + 4);
            require(start <= end && end <= 0x10ffff);
            if (cp < start) {
                cursor[0] = i;
                return -1;
            }
            if (cp <= end) {
                cursor[0] = i;
                long glyph = u32(full, p + 8) + cp - start;
                require(glyph <= 65535);
                return (int) glyph;
            }
            i++;
        }
        cursor[0] = groups;
        return -1;
    }

    /// Visits every Unicode scalar that maps to a non-zero glyph ID in range [1, glyphCount).
    void forEachMapped(int glyphCount, MappingConsumer consumer) {
        @Nullable
        MemorySegment full = formats[12];
        long fullGroups = full == null ? 0 : u32(full, 12);
        if (full != null) {
            for (long i = 0; i < fullGroups; i++) {
                long p = 16 + 12 * i;
                long start = u32(full, p), end = u32(full, p + 4);
                long startGID = u32(full, p + 8);
                require(start <= end && end <= 0x10ffff);
                for (long cp = start; cp <= end; cp++) {
                    if (!scalar((int) cp))
                        continue;
                    long gid = startGID + (cp - start);
                    require(gid <= 65535);
                    if (gid > 0 && gid < glyphCount)
                        consumer.accept((int) cp, (int) gid);
                }
            }
        }
        long[] fullCursor = { 0 };
        @Nullable
        MemorySegment bmp = formats[4];
        if (bmp != null) {
            int segBytes = u16(bmp, 6);
            int segCount = segBytes / 2;
            for (int i = 0; i < segCount; i++) {
                int end = u16(bmp, 14 + i * 2);
                int p = 16 + segBytes + i * 2;
                int start = u16(bmp, p);
                if (start == 0xffff && end == 0xffff)
                    break;
                int delta = s16(bmp, p + segBytes);
                int field = p + 2 * segBytes;
                int offset = u16(bmp, field);
                if (offset != 0)
                    require((offset & 1) == 0 && field + offset >= 16 + segBytes * 4);
                for (int cp = start; cp <= end; cp++) {
                    if (!scalar(cp))
                        continue;
                    if (full != null && glyphFormat12(full, cp, fullGroups, fullCursor) >= 0)
                        continue;
                    int gid;
                    if (offset == 0) {
                        gid = (cp + delta) & 65535;
                    } else {
                        int raw = u16(bmp, field + offset + (cp - start) * 2);
                        gid = raw == 0 ? 0 : (raw + delta) & 65535;
                    }
                    if (gid > 0 && gid < glyphCount)
                        consumer.accept(cp, gid);
                }
            }
        }
        @Nullable
        MemorySegment trimmed = formats[6];
        if (trimmed != null) {
            int first = u16(trimmed, 6), count = u16(trimmed, 8);
            fullCursor[0] = 0;
            for (int i = 0; i < count; i++) {
                int cp = first + i;
                if (!scalar(cp))
                    continue;
                int gid = u16(trimmed, 10 + 2 * i);
                if (gid > 0 && gid < glyphCount) {
                    if (full != null && glyphFormat12(full, cp, fullGroups, fullCursor) >= 0)
                        continue;
                    if (bmp != null && segment(bmp, cp) != 0)
                        continue;
                    consumer.accept(cp, gid);
                }
            }
        }
        @Nullable
        MemorySegment bytes = formats[0];
        if (bytes != null) {
            fullCursor[0] = 0;
            for (int cp = 0; cp < 256; cp++) {
                int gid = u8(bytes, 6 + cp);
                if (gid > 0 && gid < glyphCount) {
                    if (full != null && glyphFormat12(full, cp, fullGroups, fullCursor) >= 0)
                        continue;
                    if (bmp != null && segment(bmp, cp) != 0)
                        continue;
                    if (trimmed != null) {
                        int ti = cp - u16(trimmed, 6);
                        if (ti >= 0 && ti < u16(trimmed, 8) && u16(trimmed, 10 + 2 * ti) != 0)
                            continue;
                    }
                    consumer.accept(cp, gid);
                }
            }
        }
        if (!hasUnicode) {
            if (legacy6 != null) {
                int first = u16(legacy6, 6), count = u16(legacy6, 8);
                for (int i = 0; i < count; i++) {
                    int cp = first + i;
                    if (cp >= 128)
                        break;
                    int gid = u16(legacy6, 10 + 2 * i);
                    if (gid > 0 && gid < glyphCount)
                        consumer.accept(cp, gid);
                }
            }
            if (legacy0 != null) {
                for (int cp = 0; cp < 128; cp++) {
                    if (legacy6 != null) {
                        int li = cp - u16(legacy6, 6);
                        if (li >= 0 && li < u16(legacy6, 8) && u16(legacy6, 10 + 2 * li) != 0)
                            continue;
                    }
                    int gid = u8(legacy0, 6 + cp);
                    if (gid > 0 && gid < glyphCount)
                        consumer.accept(cp, gid);
                }
            }
        }
    }

    /// Both default UVS ranges and absent mappings use the base character map.
    int glyph(int cp, int selector) {
        if (!scalar(cp))
            return 0;
        @Nullable
        MemorySegment t = formats[14];
        if (t != null) {
            long p = find(t, 10, u32(t, 6), 11, selector);
            if (p >= 0) {
                long defaults = u32(t, p + 3), mappings = u32(t, p + 7);
                if (defaults != 0)
                    range(t, defaults + 4, 4 * u32(t, defaults));
                if (mappings != 0) {
                    long record = find(t, mappings + 4, u32(t, mappings), 5, cp);
                    if (record >= 0)
                        return u16(t, record + 3);
                }
            }
        }
        return glyph(cp);
    }
}
