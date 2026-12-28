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

package org.glavo.purefx.internal.prism.hal.d3d11;

import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;

/// Optional packaged DXBC takes precedence over the per-compiler source cache.
final class DXBC {
    private static final String PATH = "/org/glavo/purefx/internal/prism/shader/";
    private static final int LIMIT = 8 << 20;
    private static final int FLAGS = 1 << 15; // D3DCOMPILE_OPTIMIZATION_LEVEL3

    private DXBC() {}

    static boolean hasPackagedShaders() {
        for (String name : PureShaderCatalog.names()) {
            if (DXBC.class.getResource(PATH + name + ".dxbc") == null)
                return false;
        }
        return true;
    }

    static byte[] shader(String name, boolean vertex) {
        var layout = PureShaderCatalog.get(name);
        try (var stream = DXBC.class.getResourceAsStream(PATH + name + ".dxbc")) {
            if (stream != null) {
                var bytes = stream.readNBytes(LIMIT + 1);
                if (valid(bytes))
                    return bytes;
                throw new IllegalArgumentException("Invalid DXBC resource " + name);
            }
        } catch (IOException failure) {
            throw new IllegalStateException(name, failure);
        }
        String source = layout.source("hlsl5");
        String entry = vertex ? "vertexMain" : "fragmentMain";
        String profile = vertex ? "vs_5_0" : "ps_5_0";
        var cache = cacheFile(name, entry, profile, source);
        if (cache != null) {
            try {
                if (Files.size(cache) <= LIMIT) {
                    byte[] bytes = Files.readAllBytes(cache);
                    if (valid(bytes))
                        return bytes;
                }
            } catch (IOException | SecurityException unavailable) {
                // Cache misses and read-only home directories are harmless.
            }
        }
        byte[] bytes = compile(name, source, entry, profile);
        if (cache != null)
            save(cache, bytes);
        return bytes;
    }

    static boolean valid(byte[] bytes) {
        if (bytes.length < 32 || bytes.length > LIMIT)
            return false;
        var data = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        return data.getInt(0) == 0x43425844 && data.getInt(24) == bytes.length;
    }

    private static Path cacheFile(String name, String entry, String profile, String source) {
        if (!Boolean.parseBoolean(System.getProperty("purefx.d3d11.shaderCache", "true")))
            return null;
        try {
            var dir = System.getProperty("purefx.d3d11.shaderCacheDir");
            var root = dir == null ? Path.of(System.getProperty("user.home"), ".cache", "purefx", "dxbc")
                    : Path.of(dir);
            var token = "v1/" + compilerName() + "/" + FLAGS + "/" + entry + "/" + profile + "/" + source;
            var digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return root.resolve(name + "-" + HexFormat.of().formatHex(digest) + ".dxbc");
        } catch (NoSuchAlgorithmException | RuntimeException unavailable) {
            return null;
        }
    }

    private static void save(Path cache, byte[] bytes) {
        try {
            var dir = Files.createDirectories(cache.toAbsolutePath().getParent());
            var tmp = Files.createTempFile(dir, "dxbc", ".tmp");
            try {
                Files.write(tmp, bytes);
                Files.move(tmp, cache, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | SecurityException unavailable) {
            // Compilation succeeded. Caching is optional.
        }
    }

    private static byte[] compile(String name, String source, String entry, String profile) {
        if (!compilerAvailable())
            throw new UnsupportedOperationException("No compiler for " + name);
        try (var arena = Arena.ofConfined()) {
            var text = arena.allocateFrom(source);
            var output = arena.allocate(ADDRESS);
            var error = arena.allocate(ADDRESS);
            int hr = D3DCompile.result(text, text.byteSize() - 1, arena.allocateFrom(name), NULL, NULL,
                    arena.allocateFrom(entry), arena.allocateFrom(profile), FLAGS, 0, output, error);
            var messages = error.get(ADDRESS, 0);
            var binary = output.get(ADDRESS, 0);
            try {
                if (hr < 0) {
                    var reason = messages.address() == 0 ? Integer.toHexString(hr) : blob(messages).getString(0);
                    throw new IllegalStateException("D3DCompile failed for " + name + ": " + reason);
                }
                return blob(binary).toArray(JAVA_BYTE);
            } finally {
                if (messages.address() != 0)
                    Release.result(messages);
                if (binary.address() != 0)
                    Release.result(binary);
            }
        }
    }
}
