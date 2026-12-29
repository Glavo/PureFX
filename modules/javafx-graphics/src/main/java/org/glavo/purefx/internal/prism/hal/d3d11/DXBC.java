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
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.prism.hal.d3d11.Call.*;

/// Optional packaged DXBC takes precedence over the per-compiler source cache.
final class DXBC {
    private static final String PATH = "/org/glavo/purefx/internal/prism/shader/";
    private static final int LIMIT = 8 << 20;
    private static final int OPT_SKIP = 1 << 2; // D3DCOMPILE_SKIP_OPTIMIZATION
    private static final int OPT_LEVEL0 = 1 << 14; // D3DCOMPILE_OPTIMIZATION_LEVEL0
    private static final int OPT_LEVEL1 = 0; // D3DCOMPILE_OPTIMIZATION_LEVEL1
    private static final int OPT_LEVEL2 = (1 << 14) | (1 << 15); // D3DCOMPILE_OPTIMIZATION_LEVEL2
    private static final int OPT_LEVEL3 = 1 << 15; // D3DCOMPILE_OPTIMIZATION_LEVEL3
    private static final ThreadLocal<MessageDigest> SHA256 = ThreadLocal.withInitial(() -> {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    });

    private DXBC() {}

    static int optimizationFlags(@Nullable String level) {
        if (level == null || level.isBlank())
            return OPT_LEVEL3;
        return switch (level.trim().toLowerCase(Locale.ROOT)) {
            case "skip" -> OPT_SKIP;
            case "0" -> OPT_LEVEL0;
            case "1" -> OPT_LEVEL1;
            case "2" -> OPT_LEVEL2;
            case "3" -> OPT_LEVEL3;
            default -> OPT_LEVEL3;
        };
    }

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
        int flags = optimizationFlags(System.getProperty("purefx.d3d11.shaderOptLevel"));
        String probeCompiler = preferredCompilerName();
        var cache = probeCompiler == null ? null : cacheFile(name, probeCompiler, entry, profile, flags, source);
        if (cache != null) {
            try (var input = Files.newInputStream(cache)) {
                byte[] bytes = input.readNBytes(LIMIT + 1);
                if (valid(bytes))
                    return bytes;
            } catch (IOException | SecurityException unavailable) {
                // Cache misses and read-only home directories are harmless.
            }
        }
        byte[] bytes = compile(name, source, entry, profile, flags);
        String actualCompiler = compilerName();
        var savePath = actualCompiler.equals(probeCompiler) && cache != null
                ? cache
                : cacheFile(name, actualCompiler, entry, profile, flags, source);
        if (savePath != null)
            save(savePath, bytes);
        return bytes;
    }

    static boolean valid(byte[] bytes) {
        if (bytes.length < 32 || bytes.length > LIMIT)
            return false;
        var data = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        return data.getInt(0) == 0x43425844 && data.getInt(24) == bytes.length;
    }

    static @Nullable Path cacheFile(String name, String compiler, String entry, String profile, int flags,
            String source) {
        if (!Boolean.parseBoolean(System.getProperty("purefx.d3d11.shaderCache", "true")))
            return null;
        try {
            var dir = System.getProperty("purefx.d3d11.shaderCacheDir");
            var root = dir == null ? Path.of(System.getProperty("user.home"), ".cache", "purefx", "dxbc")
                    : Path.of(dir);
            var token = "v1/" + compiler + "/" + flags + "/" + entry + "/" + profile + "/" + source;
            var sha = SHA256.get();
            sha.reset();
            var digest = sha.digest(token.getBytes(StandardCharsets.UTF_8));
            return root.resolve(name + "-" + HexFormat.of().formatHex(digest) + ".dxbc");
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static void save(Path cache, byte[] bytes) {
        try {
            var dir = Files.createDirectories(cache.toAbsolutePath().getParent());
            var tmp = Files.createTempFile(dir, "dxbc", ".tmp");
            try {
                Files.write(tmp, bytes);
                try {
                    Files.move(tmp, cache, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(tmp, cache, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | SecurityException unavailable) {
            // Compilation succeeded. Caching is optional.
        }
    }

    private static byte[] compile(String name, String source, String entry, String profile, int flags) {
        if (!compilerAvailable())
            throw new UnsupportedOperationException("No compiler for " + name);
        try (var arena = Arena.ofConfined()) {
            var text = arena.allocateFrom(source);
            var output = arena.allocate(ADDRESS);
            var error = arena.allocate(ADDRESS);
            int hr = D3DCompile.result(text, text.byteSize() - 1, arena.allocateFrom(name), NULL, NULL,
                    arena.allocateFrom(entry), arena.allocateFrom(profile), flags, 0, output, error);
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
