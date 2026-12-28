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

package org.glavo.purefx.internal.glass.win32.internal;

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Read-only registry key using the original wide-character query API.
@NotNullByDefault
public final class Win32Registry implements AutoCloseable {
    /// Registry hive for machine-wide settings (`HKEY_LOCAL_MACHINE`).
    static final int HKEY_LOCAL_MACHINE = 0x80000002;

    /// Registry hive for per-user settings (`HKEY_CURRENT_USER`).
    static final int HKEY_CURRENT_USER = 0x80000001;

    /// Subkey storing registered TrueType, OpenType, and collection font files.
    static final String FONTS_KEY = "SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion\\Fonts";

    /// Win32 error code indicating no further registry values remain.
    private static final int ERROR_NO_MORE_ITEMS = 259;

    /// Win32 error code indicating the caller buffer must be enlarged.
    private static final int ERROR_MORE_DATA = 234;

    /// Registry value types carrying UTF-16 text.
    private static final int REG_SZ = 1;
    private static final int REG_EXPAND_SZ = 2;
    private static final int REG_MULTI_SZ = 7;

    /// Safety caps preventing unbounded buffer growth on malformed registry entries.
    private static final int MAX_NAME_CHARS = 65536;
    private static final int MAX_DATA_BYTES = 1 << 20;

    /// Matches `%VAR%` environment placeholders inside `REG_EXPAND_SZ` values.
    private static final Pattern ENV_VAR = Pattern.compile("%([^%]+)%");

    /// Key with KEY_QUERY_VALUE access.
    final MemorySegment handle;

    /// Owns an open registry key.
    private Win32Registry(MemorySegment handle) {
        this.handle = handle;
    }

    /// Returns null for missing or inaccessible keys.
    static @Nullable Win32Registry open(int root, String path, Arena arena) {
        var out = arena.allocate(ADDRESS);
        if (RegOpenKeyExW.number(MemorySegment.ofAddress(root), arena.allocateFrom(path, UTF_16LE),
                0, 1, out) != 0)
            return null;
        return new Win32Registry(out.get(ADDRESS, 0));
    }

    /// Reads a DWORD only if both the type and size match.
    int number(String name, int fallback, Arena arena) {
        var value = arena.allocate(JAVA_INT);
        var type = arena.allocate(JAVA_INT);
        var bytes = arena.allocateFrom(JAVA_INT, 4);
        return RegQueryValueExW.number(handle, arena.allocateFrom(name, UTF_16LE), NULL, type, value, bytes) == 0
                && type.get(JAVA_INT, 0) == 4 && bytes.get(JAVA_INT, 0) == 4 ? value.get(JAVA_INT, 0) : fallback;
    }

    /// Reads a single `REG_SZ` or `REG_EXPAND_SZ` value, or `null` if absent or another type.
    @Nullable
    String string(String name, Arena arena) {
        var keyName = arena.allocateFrom(name, UTF_16LE);
        var type = arena.allocate(JAVA_INT);
        var bytes = arena.allocate(JAVA_INT);
        int status = RegQueryValueExW.number(handle, keyName, NULL, type, NULL, bytes);
        if (status != 0 && status != ERROR_MORE_DATA)
            return null;
        int kind = type.get(JAVA_INT, 0);
        int length = bytes.get(JAVA_INT, 0);
        if ((kind != REG_SZ && kind != REG_EXPAND_SZ) || length <= 0 || length > MAX_DATA_BYTES)
            return null;
        var data = arena.allocate(length, 2);
        bytes.set(JAVA_INT, 0, length);
        if (RegQueryValueExW.number(handle, keyName, NULL, type, data, bytes) != 0)
            return null;
        String value = decodeWide(data, Math.min(length, bytes.get(JAVA_INT, 0)));
        return kind == REG_EXPAND_SZ ? expandEnvironment(value) : value;
    }

    /// Reads a `REG_MULTI_SZ` value as individual non-empty strings.
    @Unmodifiable
    List<String> multiString(String name, Arena arena) {
        var keyName = arena.allocateFrom(name, UTF_16LE);
        var type = arena.allocate(JAVA_INT);
        var bytes = arena.allocate(JAVA_INT);
        int status = RegQueryValueExW.number(handle, keyName, NULL, type, NULL, bytes);
        if (status != 0 && status != ERROR_MORE_DATA)
            return List.of();
        int kind = type.get(JAVA_INT, 0);
        int length = bytes.get(JAVA_INT, 0);
        if (kind != REG_MULTI_SZ || length <= 0 || length > MAX_DATA_BYTES)
            return List.of();
        var data = arena.allocate(length, 2);
        bytes.set(JAVA_INT, 0, length);
        if (RegQueryValueExW.number(handle, keyName, NULL, type, data, bytes) != 0)
            return List.of();
        long safeBytes = Math.min(length, bytes.get(JAVA_INT, 0)) & ~1L;
        var result = new ArrayList<String>();
        long start = 0;
        for (long offset = 0; offset < safeBytes; offset += 2) {
            if (data.get(JAVA_SHORT, offset) == 0) {
                if (offset == start)
                    break;
                String item = new String(data.asSlice(start, offset - start).toArray(JAVA_BYTE), UTF_16LE);
                if (!item.isBlank())
                    result.add(item);
                start = offset + 2;
            }
        }
        if (start < safeBytes) {
            String tail = new String(data.asSlice(start, safeBytes - start).toArray(JAVA_BYTE), UTF_16LE);
            if (!tail.isBlank())
                result.add(tail);
        }
        return List.copyOf(result);
    }

    /// Enumerates all `REG_SZ` and `REG_EXPAND_SZ` values under this key.
    Map<String, String> enumerateStringValues(Arena arena) {
        var result = new LinkedHashMap<String, String>();
        int nameCap = 256;
        int dataCap = 1024;
        MemorySegment nameBuf = arena.allocate(nameCap * 2L, 2);
        MemorySegment dataBuf = arena.allocate(dataCap, 2);
        MemorySegment nameLen = arena.allocate(JAVA_INT);
        MemorySegment type = arena.allocate(JAVA_INT);
        MemorySegment dataLen = arena.allocate(JAVA_INT);
        for (int index = 0;;) {
            nameLen.set(JAVA_INT, 0, nameCap);
            dataLen.set(JAVA_INT, 0, dataCap);
            int status = RegEnumValueW.number(handle, index, nameBuf, nameLen, NULL, type, dataBuf, dataLen);
            if (status == ERROR_NO_MORE_ITEMS)
                break;
            if (status == ERROR_MORE_DATA) {
                int neededData = dataLen.get(JAVA_INT, 0);
                if (neededData > dataCap) {
                    if (neededData > MAX_DATA_BYTES) {
                        index++;
                        continue;
                    }
                    dataCap = neededData;
                    dataBuf = arena.allocate(dataCap, 2);
                } else if (nameCap < MAX_NAME_CHARS) {
                    nameCap = Math.min(nameCap * 2, MAX_NAME_CHARS);
                    nameBuf = arena.allocate(nameCap * 2L, 2);
                } else {
                    index++;
                }
                continue;
            }
            if (status != 0)
                break;
            index++;
            int kind = type.get(JAVA_INT, 0);
            if (kind != REG_SZ && kind != REG_EXPAND_SZ)
                continue;
            int chars = Math.min(nameCap, nameLen.get(JAVA_INT, 0));
            int bytes = Math.min(dataCap, dataLen.get(JAVA_INT, 0));
            String rawName = decodeWide(nameBuf, chars * 2L);
            String rawValue = decodeWide(dataBuf, bytes);
            if (kind == REG_EXPAND_SZ)
                rawValue = expandEnvironment(rawValue);
            result.put(rawName, rawValue);
        }
        return result;
    }

    /// Enumerates installed font files from HKLM and HKCU, indexed by normalized lowercase face label.
    public static @Unmodifiable Map<String, Path> installedFontFiles() {
        if (!WindowsABI.isSupported() || !Win32Registry.class.getModule().isNativeAccessEnabled())
            return Map.of();
        try (var arena = Arena.ofConfined()) {
            var raw = new LinkedHashMap<String, String>();
            for (int hive : new int[] { HKEY_LOCAL_MACHINE, HKEY_CURRENT_USER }) {
                try (@Nullable
                var key = open(hive, FONTS_KEY, arena)) {
                    if (key != null)
                        raw.putAll(key.enumerateStringValues(arena));
                }
            }
            return Collections.unmodifiableMap(
                    Win32FontDiscovery.parseRegistryFonts(raw, Win32FontDiscovery.systemFontsDirectory()));
        } catch (LinkageError | UnsupportedOperationException unavailable) {
            return Map.of();
        }
    }

    /// Decodes a UTF-16LE buffer up to its first NUL terminator or `byteLength`.
    static String decodeWide(MemorySegment segment, long byteLength) {
        long safeBytes = byteLength & ~1L;
        if (safeBytes <= 0)
            return "";
        for (long offset = 0; offset < safeBytes; offset += 2) {
            if (segment.get(JAVA_SHORT, offset) == 0)
                return new String(segment.asSlice(0, offset).toArray(JAVA_BYTE), UTF_16LE);
        }
        return new String(segment.asSlice(0, safeBytes).toArray(JAVA_BYTE), UTF_16LE);
    }

    /// Replaces `%VAR%` placeholders using the process environment when defined.
    private static String expandEnvironment(String input) {
        if (input.indexOf('%') < 0)
            return input;
        var matcher = ENV_VAR.matcher(input);
        var expanded = new StringBuilder(input.length());
        while (matcher.find()) {
            @Nullable
            String replacement = System.getenv(matcher.group(1));
            matcher.appendReplacement(expanded, java.util.regex.Matcher.quoteReplacement(
                    replacement != null ? replacement : matcher.group(0)));
        }
        matcher.appendTail(expanded);
        return expanded.toString();
    }

    /// Releases the key.
    @Override
    public void close() {
        RegCloseKey.number(handle);
    }
}
