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

package test.org.glavo.purefx.glass.web;

import org.glavo.purefx.internal.glass.web.net.JsonCodec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonCodecTest {
    @Test
    void roundTripsBrowserMessages() {
        var data = Map.of("id", Long.MAX_VALUE, "scale", 1.25, "text", "\n\"\\\uD83D\uDE00\uD800",
                "keys", List.of(1L, true, false));
        assertEquals(data, JsonCodec.parseObject(JsonCodec.stringify(data)));
        assertEquals("[[1,2],null]", JsonCodec.stringify(new Object[]{new int[]{1, 2}, null}));
        assertNull(JsonCodec.parse(" null "));
    }

    @Test
    void rejectsMalformedOrAmbiguousData() {
        for (String document : List.of("{\"x\":null,\"x\":1}", "[]x", "[1,]", "\"\n\"", "\"\\x\"",
                "1e400", "[01]", "[1.]", "[-]", "[.5]", "[".repeat(70) + "]".repeat(70))) {
            assertThrows(IllegalArgumentException.class, () -> JsonCodec.parse(document), document);
        }
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.parseObject("[1]"));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.stringify(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> JsonCodec.stringify(Map.of(1, false)));
    }
}
