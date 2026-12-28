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

package org.glavo.purefx.internal.font.color;

import org.jetbrains.annotations.*;

import java.util.Arrays;

/// Decoded UTF-8 artwork shared by an inclusive OpenType glyph range.
@NotNullByDefault
public record SVGGlyphDocument(int startGlyphID, int endGlyphID, byte @Unmodifiable [] xmlUtf8) {
    /// Takes a snapshot of the document bytes.
    public SVGGlyphDocument {
        if (startGlyphID < 0 || endGlyphID < startGlyphID || endGlyphID > 65535)
            throw new IllegalArgumentException("Invalid SVG glyph range");
        xmlUtf8 = xmlUtf8.clone();
    }

    /// Returns a private copy of the XML.
    @Override
    public byte @Unmodifiable [] xmlUtf8() {
        return xmlUtf8.clone();
    }

    /// Compares ranges and decoded contents.
    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof SVGGlyphDocument d && startGlyphID == d.startGlyphID
                && endGlyphID == d.endGlyphID && Arrays.equals(xmlUtf8, d.xmlUtf8);
    }

    /// Includes the decoded contents.
    @Override
    public int hashCode() {
        return 31 * (31 * startGlyphID + endGlyphID) + Arrays.hashCode(xmlUtf8);
    }
}
