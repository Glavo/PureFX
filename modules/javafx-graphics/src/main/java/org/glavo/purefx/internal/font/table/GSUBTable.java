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

package org.glavo.purefx.internal.font.table;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.purefx.internal.font.internal.Bytes.*;
import static org.glavo.purefx.internal.font.table.OpenTypeLayout.*;

/// Read-only GSUB queries over caller-owned, stable storage.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GSUBTable {
    /// Table-relative address space.
    private final MemorySegment data;

    /// Shared layout directories.
    private final OpenTypeLayout layout;

    /// Borrows a complete GSUB table.
    public GSUBTable(MemorySegment table) {
        data = table.asReadOnly();
        layout = new OpenTypeLayout(data, 7);
    }

    /// Script, language, feature and lookup access.
    public OpenTypeLayout layout() {
        return layout;
    }

    /// Number of lookups.
    public int lookupCount() {
        return layout.lookupCount();
    }

    /// Effective lookup type after extension resolution.
    public int lookupType(int lookup) {
        return layout.lookupType(lookup);
    }

    /// Lookup flags.
    public int lookupFlag(int lookup) {
        return layout.lookupFlag(lookup);
    }

    /// Filtering set index or -1.
    public int markFilteringSet(int lookup) {
        return layout.markFilteringSet(lookup);
    }

    /// Number of subtables.
    public int subtableCount(int lookup) {
        return layout.subtableCount(lookup);
    }

    /// Table-relative offset after extension resolution.
    public int subtableOffset(int lookup, int ordinal) {
        return layout.subtableOffset(lookup, ordinal);
    }

    /// Returns the substitute or -1 when the input is uncovered.
    public int lookupSingleSubst(int subtableOffset, int glyphID) {
        int p = subtableOffset;
        int format = u16(data, p);
        require(format == 1 || format == 2);
        int i = coverageIndex(data, ref(data, p, p + 2L), glyphID);
        if (i < 0)
            return -1;
        if (format == 1)
            return (glyphID + s16(data, p + 4L)) & 65535;
        index(i, u16(data, p + 4L));
        return u16(data, p + 6L + 2L * i);
    }

    /// Resolves a sequence, alternate set or ligature set by its input coverage.
    private int set(int p, int glyph) {
        require(u16(data, p) == 1);
        int i = coverageIndex(data, ref(data, p, p + 2L), glyph);
        if (i < 0)
            return 0;
        index(i, u16(data, p + 4L));
        return ref(data, p, p + 6L + 2L * i);
    }

    /// Reads the size of an optional counted array.
    private int size(int set) {
        if (set == 0)
            return 0;
        int n = u16(data, set);
        range(data, set + 2L, 2L * n);
        return n;
    }

    /// Reads an indexed glyph from a required sequence.
    private int item(int set, int ordinal) {
        index(ordinal, size(set));
        return u16(data, set + 2L + 2L * ordinal);
    }

    /// MultipleSubst sequence length, zero when absent.
    public int multipleCount(int subtableOffset, int glyphID) {
        return size(set(subtableOffset, glyphID));
    }

    /// Indexed replacement glyph in a MultipleSubst sequence.
    public int multipleGlyph(int subtableOffset, int glyphID, int ordinal) {
        return item(set(subtableOffset, glyphID), ordinal);
    }

    /// AlternateSubst set size, zero when absent.
    public int alternateCount(int subtableOffset, int glyphID) {
        return size(set(subtableOffset, glyphID));
    }

    /// Indexed alternate glyph.
    public int alternateGlyph(int subtableOffset, int glyphID, int ordinal) {
        return item(set(subtableOffset, glyphID), ordinal);
    }

    /// Number of candidates beginning with this glyph.
    public int ligatureCount(int subtableOffset, int firstGlyph) {
        return size(set(subtableOffset, firstGlyph));
    }

    /// Table-relative Ligature record offset in preference order.
    public int ligatureOffset(int subtableOffset, int firstGlyph, int ordinal) {
        int base = set(subtableOffset, firstGlyph);
        return offset(data, base, item(base, ordinal));
    }

    /// Output glyph of a Ligature record.
    public int ligatureGlyph(int ligatureOffset) {
        return u16(data, ligatureOffset);
    }

    /// Number of trailing components, excluding the first covered glyph.
    public int componentCount(int ligatureOffset) {
        int n = u16(data, ligatureOffset + 2L);
        require(n >= 1);
        range(data, ligatureOffset + 4L, 2L * (n - 1));
        return n - 1;
    }

    /// Zero-based trailing component, excluding the first covered glyph.
    public int componentGlyph(int ligatureOffset, int ordinal) {
        index(ordinal, componentCount(ligatureOffset));
        return u16(data, ligatureOffset + 4L + 2L * ordinal);
    }
}
