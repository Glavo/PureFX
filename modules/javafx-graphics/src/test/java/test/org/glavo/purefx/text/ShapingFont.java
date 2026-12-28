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

package test.org.glavo.purefx.text;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;

/// Synthetic TrueType face adapted from Oruto's TestFontBuilder. Each glyph
/// advances 600 units at 1000 units per em before OpenType adjustments.
final class ShapingFont {
    private static final int COUNT = 64;

    private static byte[] words(int... values) {
        var b = ByteBuffer.allocate(2 * values.length);
        for (int value : values)
            b.putShort((short) value);
        return b.array();
    }

    private static byte[] join(byte[]... parts) {
        int length = 0;
        for (var part : parts)
            length += part.length;
        var b = ByteBuffer.allocate(length);
        for (var part : parts)
            b.put(part);
        return b.array();
    }

    private static byte[] names() {
        var names = Map.of(1, "PureFX Test", 2, "Regular", 4, "PureFX Test Regular", 6, "PureFXTest-Regular");
        int start = 6 + 12 * names.size();
        var data = ByteBuffer.allocate(256).put(words(0, names.size(), start));
        int length = 0;
        for (var name : new TreeMap<>(names).entrySet()) {
            var bytes = name.getValue().getBytes(StandardCharsets.UTF_16BE);
            data.put(words(3, 1, 0x409, name.getKey(), bytes.length, length)).put(start + length, bytes);
            length += bytes.length;
        }
        return data.array();
    }

    private static byte[] cmap() {
        // Glyphs 1..6 are ASCII, 7 is a mark, 8..9 Arabic, 10..11 Devanagari,
        // 12..15 CJK, 16..18 the woman-technologist sequence.
        var map = new TreeMap<Integer, Integer>();
        int id = 1;
        for (int cp : " AVfiB\u0301\u0628\u062a\u0915\u093f\u4e2d\u65e5\u3042\ud55c\ud83d\udc69\u200d\ud83d\udcbb"
                .codePoints().toArray()) {
            map.put(cp, id++);
        }
        int size = 16 + 12 * map.size();
        var data = ByteBuffer.allocate(12 + size).put(words(0, 1, 3, 10)).putInt(12)
                .put(words(12, 0)).putInt(size).putInt(0).putInt(map.size());
        map.forEach((cp, glyph) -> data.putInt(cp).putInt(cp).putInt(glyph));
        return data.array();
    }

    private static byte[] layout(Map<String, byte[]> features) {
        int count = features.size();
        var scripts = ByteBuffer.allocate(20 + 2 * count).put(words(1)).putInt(0x44464c54)
                .put(words(8, 4, 0, 0, 65535, count));
        var records = ByteBuffer.allocate(2 + 12 * count).putShort((short) count);
        var offsets = ByteBuffer.allocate(2 + 2 * count).putShort((short) count);
        byte[] lookups = new byte[0];
        int i = 0;
        for (var feature : new TreeMap<>(features).entrySet()) {
            scripts.putShort((short) i);
            int offset = 2 + count * 6 + i * 6;
            records.put(feature.getKey().getBytes(StandardCharsets.US_ASCII)).putShort((short) offset)
                    .put(offset, words(0, 1, i));
            offsets.putShort((short) (offsets.capacity() + lookups.length));
            lookups = join(lookups, feature.getValue());
            i++;
        }
        int start = 10 + scripts.capacity();
        return join(words(1, 0, 10, start, start + records.capacity()),
                scripts.array(), records.array(), offsets.array(), lookups);
    }

    private static byte[] form(int delta) {
        return words(1, 0, 1, 8, 1, 6, delta, 1, 2, 8, 9);
    }

    static byte[] bytes() {
        var tables = new TreeMap<String, byte[]>();
        tables.put("name", names());
        tables.put("cmap", cmap());
        tables.put("head", ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0)
                .putInt(0x5f0f3cf5).put(words(0, 1000)).position(36).put(words(0, 0, 200, 400, 0, 8, 2, 0, 0)).array());
        tables.put("maxp", ByteBuffer.allocate(32).putInt(0x10000).put(words(COUNT, 4, 1, 0, 0, 1)).array());
        tables.put("post", ByteBuffer.allocate(32).putInt(0x30000).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(0x10000).put(words(800, -200, 0, 600))
                .putShort(34, (short) 1).array());
        tables.put("hmtx", join(words(600), new byte[COUNT * 2]));
        tables.put("glyf", new byte[4]);
        tables.put("loca", new byte[(COUNT + 1) * 2]);
        tables.put("GDEF", words(1, 0, 12, 0, 0, 0, 2, 1, 7, 7, 3));
        tables.put("GSUB", layout(Map.of(
                "liga", words(4, 8, 1, 8, 1, 18, 1, 8, 1, 4, 20, 2, 5, 1, 1, 4),
                "rlig", words(4, 0, 1, 8, 1, 20, 1, 8, 1, 4, 21, 3, 17, 18, 1, 1, 16),
                "init", form(20), "medi", form(30), "fina", form(40))));
        tables.put("GPOS", layout(Map.of(
                "kern", words(2, 0, 1, 8, 1, 18, 4, 0, 1, 12, 1, 3, -100, 1, 1, 2),
                "mark", words(4, 0, 1, 8, 1, 12, 18, 1, 24, 36, 1, 1, 7, 1, 1, 2,
                        1, 0, 6, 1, 20, 50, 1, 4, 1, 120, 450))));
        return pack(tables);
    }

    private static int checksum(ByteBuffer bytes, int start, int end) {
        int sum = 0;
        for (int i = start; i < end; i += 4)
            sum += bytes.getInt(i);
        return sum;
    }

    private static byte[] pack(Map<String, byte[]> tables) {
        int n = tables.size(), power = Integer.highestOneBit(n);
        int offset = 12 + n * 16;
        int size = offset;
        for (var bytes : tables.values())
            size += (bytes.length + 3) & ~3;
        var file = ByteBuffer.allocate(size).putInt(0x10000)
                .put(words(n, power * 16, Integer.numberOfTrailingZeros(power), (n - power) * 16));
        int head = 0;
        for (var table : tables.entrySet()) {
            if ("head".equals(table.getKey()))
                head = offset;
            var bytes = table.getValue();
            file.put(offset, bytes).put(table.getKey().getBytes(StandardCharsets.US_ASCII))
                    .putInt(checksum(file, offset, offset + bytes.length)).putInt(offset).putInt(bytes.length);
            offset += (bytes.length + 3) & ~3;
        }
        file.putInt(head + 8, 0xb1b0afba - checksum(file, 0, size));
        return file.array();
    }
}
