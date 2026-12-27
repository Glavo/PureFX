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

package org.glavo.purefx.internal.web.system;

import java.lang.foreign.*;
import java.nio.file.*;
import java.util.List;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static org.glavo.purefx.internal.web.system.WebViewSystemMetadata.*;

/// Resolves installed Evergreen binaries without modifying the DLL search path.
@SuppressWarnings("restricted")
public final class WebView2Locator {
    /// Edge Update registration for the shared browser runtime.
    private static final String KEY = "Microsoft\\EdgeUpdate\\Clients\\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}";
    /// No instances.
    private WebView2Locator() {}

    /// Supports both versioned and direct application roots.
    public static Path resolve(Path root, String version, String arch) {
        if (!List.of("x64", "arm64").contains(arch) || !version.matches("[0-9]+(\\.[0-9]+)*")) return null;
        for (var dir : List.of(root.resolve(version), root)) {
            var dll = dir.resolve("EBWebView").resolve(arch).resolve("EmbeddedBrowserWebView.dll");
            if (Files.isRegularFile(dll)) return dll.toAbsolutePath();
        }
        return null;
    }

    /// Reads bounded REG_SZ data even when the registry omits the final terminator.
    private static String read(MemorySegment query, MemorySegment key, String name, Arena arena) {
        var out = arena.allocate(65_538, 2);
        var type = arena.allocate(JAVA_INT);
        var size = arena.allocateFrom(JAVA_INT, 65_536);
        int result = (int) call("ipppppp", query, key, arena.allocateFrom(name, UTF_16LE), NULL, type, out, size);
        int length = size.get(JAVA_INT, 0);
        return result == 0 && type.get(JAVA_INT, 0) == 1 && length > 0 && length <= 65_536 && length % 2 == 0
                ? out.getString(0, UTF_16LE) : "";
    }

    /// A standalone loader is usable only if it reports an installed browser runtime.
    private static boolean hasRuntime(Path loader, Path system) {
        if (!loader.isAbsolute() || !Files.isRegularFile(loader)) return false;
        try (var arena = Arena.ofConfined()) {
            var library = SymbolLookup.libraryLookup(loader, arena);
            var version = symbol(library, "GetAvailableCoreWebView2BrowserVersionString");
            var free = symbol(SymbolLookup.libraryLookup(system.resolve("ole32.dll"), arena), "CoTaskMemFree");
            var out = arena.allocate(ADDRESS);
            int result = (int) call("ipp", version, NULL, out);
            var text = out.get(ADDRESS, 0);
            if (text.address() == 0) return false;
            call("vp", free, text);
            return result >= 0;
        } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) {
            return false;
        }
    }

    /// Probes the registered runtime before considering an application-supplied loader.
    public static Path locateRuntime() {
        if (!System.getProperty("os.name").startsWith("Windows") || ADDRESS.byteSize() != 8) return null;
        String arch = System.getProperty("os.arch").equals("aarch64") ? "arm64" : "x64";
        String root = System.getenv("SystemRoot");
        var system = Path.of(root == null || root.isBlank() ? "C:\\Windows" : root, "System32");
        try (var arena = Arena.ofConfined()) {
            if (SymbolLookup.libraryLookup(system.resolve("shlwapi.dll"), arena).find("SHCreateMemStream").isEmpty())
                return null;
            var registry = SymbolLookup.libraryLookup(system.resolve("advapi32.dll"), arena);
            var open = symbol(registry, "RegOpenKeyExW");
            var query = symbol(registry, "RegQueryValueExW");
            var close = symbol(registry, "RegCloseKey");
            var out = arena.allocate(ADDRESS);
            for (int hive : new int[]{0x80000002, 0x80000001}) {
                String name = (hive == 0x80000002 ? "SOFTWARE\\WOW6432Node\\" : "Software\\") + KEY;
                if ((int) call("ippiip", open, MemorySegment.ofAddress(hive), arena.allocateFrom(name, UTF_16LE),
                        0, 1, out) != 0) continue;
                var key = out.get(ADDRESS, 0);
                try {
                    String location = read(query, key, "location", arena);
                    if (location.isBlank()) continue;
                    var dll = resolve(Path.of(location), read(query, key, "pv", arena), arch);
                    if (dll != null) return dll;
                } finally {
                    call("ip", close, key);
                }
            }
        } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) {
            return null;
        }
        for (var dir : System.getProperty("java.library.path", "").split(";")) {
            if (dir.isBlank()) continue;
            var loader = Path.of(dir, "WebView2Loader.dll");
            if (hasRuntime(loader, system)) return loader;
        }
        return ProcessHandle.current().info().command().map(Path::of)
                .map(path -> path.resolveSibling("WebView2Loader.dll"))
                .filter(path -> hasRuntime(path, system)).orElse(null);
    }
}
