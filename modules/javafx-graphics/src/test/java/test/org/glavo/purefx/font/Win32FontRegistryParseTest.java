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

import org.glavo.purefx.internal.glass.win32.internal.Win32FontDiscovery;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/// Cross-platform unit tests for Windows registry font and FontLink parsing.
@NotNullByDefault
class Win32FontRegistryParseTest {
    @Test
    void parsesRegistryNamesAndSplitsCollections(@TempDir Path dir) {
        var raw = new LinkedHashMap<String, String>();
        raw.put("Segoe UI (TrueType)", "segoeui.ttf");
        raw.put("Microsoft YaHei & Microsoft YaHei UI (TrueType)", "msyh.ttc");
        raw.put("David Regular (TrueType)", "david.ttf");
        raw.put("Custom OpenType (OpenType)", dir.resolve("custom.otf").toString());
        raw.put("Legacy Raster (All res)", "vgafix.fon");
        raw.put("Bitmapped", "courier.fon");
        raw.put("MiSans (TrueType)", dir.resolve("MiSans.ttf").toString());

        var parsed = Win32FontDiscovery.parseRegistryFonts(raw, dir);
        assertEquals(dir.resolve("segoeui.ttf"), parsed.get("segoe ui"));
        assertEquals(dir.resolve("msyh.ttc"), parsed.get("microsoft yahei"));
        assertEquals(dir.resolve("msyh.ttc"), parsed.get("microsoft yahei ui"));
        assertEquals(dir.resolve("david.ttf"), parsed.get("david regular"));
        assertEquals(dir.resolve("david.ttf"), parsed.get("david"));
        assertEquals(dir.resolve("custom.otf"), parsed.get("custom opentype"));
        assertEquals(dir.resolve("MiSans.ttf"), parsed.get("misans"));
        assertFalse(parsed.containsKey("legacy raster"));
        assertFalse(parsed.containsKey("bitmapped"));
    }

    @Test
    void parsesFontLinkLinesAndDeduplicates(@TempDir Path dir) {
        var lines = List.of(
                "SEGOEUI.TTF,Segoe UI,120,80",
                "SEGOEUI.TTF,Segoe UI",
                "MSYH.TTC,Microsoft YaHei UI,128,96",
                "SIMSUN.TTC",
                "BAD.FON,Bad Raster",
                "   ");
        var fallbacks = Win32FontDiscovery.parseFontLinkEntries(lines, dir);
        assertEquals(3, fallbacks.size());
        assertEquals("Segoe UI", fallbacks.get(0).name());
        assertEquals(dir.resolve("SEGOEUI.TTF"), fallbacks.get(0).path());
        assertEquals("Microsoft YaHei UI", fallbacks.get(1).name());
        assertEquals(dir.resolve("MSYH.TTC"), fallbacks.get(1).path());
        assertNull(fallbacks.get(2).name());
        assertEquals(dir.resolve("SIMSUN.TTC"), fallbacks.get(2).path());
    }
}
