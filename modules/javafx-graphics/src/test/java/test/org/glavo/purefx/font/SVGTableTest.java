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

package test.org.glavo.purefx.font;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.util.zip.GZIPOutputStream;
import org.glavo.purefx.internal.font.*;
import static test.org.glavo.purefx.font.TestFontBuilder.*;

/// Shared document ranges, lazy decoding and malformed directory handling.
@NotNullByDefault
final class SVGTableTest {
    /// Builds a two-range SVG list.
    private static FontFace font(int second, byte[] xml) {
        var table = cat(words(0), ints(10, 0), words(2, 1, 3), ints(26, xml.length),
                words(second, 7), ints(26, xml.length), xml);
        return FontFace.parse(new TestFontBuilder().put(TableTag.SVG, table).build());
    }

    /// Encodes a document for the gzip path.
    private static byte[] gzip(byte[] bytes) throws IOException {
        var result = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(result)) {
            out.write(bytes);
        }
        return result.toByteArray();
    }

    /// Both encodings expose the same immutable UTF-8 bytes.
    @Test
    void ranges() throws IOException {
        byte[] xml = "<svg/>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (byte[] data : new byte[][] { xml, gzip(xml) }) {
            var face = font(5, data);
            assertTrue(face.hasSVGOutlines());
            assertFalse(face.hasSVGGlyph(4));
            assertNull(face.findSVGGlyph(8));
            var doc = java.util.Objects.requireNonNull(face.findSVGGlyph(2));
            assertSame(doc, face.findSVGGlyph(3));
            assertEquals(1, doc.startGlyphID());
            assertArrayEquals(xml, doc.xmlUtf8());
            assertTrue(face.hasSVGGlyph(7));
            assertThrows(IndexOutOfBoundsException.class, () -> face.hasSVGGlyph(12));
        }
    }

    /// Invalid ranges and oversized or corrupt payloads fail before XML parsing.
    @Test
    void invalid() throws IOException {
        assertThrows(CorruptFontException.class, () -> font(3, bytes(1)).hasSVGGlyph(1));
        assertThrows(CorruptFontException.class, () -> font(4, bytes(31, 139)).findSVGGlyph(1));
        var face = font(5, gzip(new byte[16 * 1024 * 1024 + 1]));
        assertThrows(CorruptFontException.class, () -> face.findSVGGlyph(1));
    }
}
