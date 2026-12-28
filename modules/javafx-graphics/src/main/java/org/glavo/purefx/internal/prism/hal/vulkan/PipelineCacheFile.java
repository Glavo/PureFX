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

package org.glavo.purefx.internal.prism.hal.vulkan;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.zip.CRC32;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Optional per-driver cache. A checksum trailer protects opaque driver data from torn writes.
final class PipelineCacheFile {
    /// Maximum retained cache size including the checksum.
    static final int LIMIT = 64 << 20;

    /// First 32 bytes of a version-one Vulkan cache.
    private final byte[] header;

    /// Null disables persistence without disabling in-memory cache reuse.
    private final Path path;

    /// Selects the cache for the exact physical device and driver build.
    PipelineCacheFile(MemorySegment properties) {
        var bytes = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(32).putInt(1);
        bytes.putInt(properties.get(JAVA_INT, 8)).putInt(properties.get(JAVA_INT, 12));
        bytes.put(properties.asSlice(276, 16).toArray(JAVA_BYTE));
        header = bytes.array();
        String file = HexFormat.of().formatHex(header, 8, 32) + "-"
                + Integer.toUnsignedString(properties.get(JAVA_INT, 4)) + ".vkcache";
        path = cachePath(file);
    }

    /// A sandbox lacking a writable user directory can always compile from scratch.
    private static Path cachePath(String file) {
        try {
            if (!Boolean.parseBoolean(System.getProperty("purefx.vulkan.pipelineCache", "true")))
                return null;
            String dir = System.getProperty("purefx.vulkan.pipelineCacheDir");
            if (dir != null)
                return Path.of(dir).resolve(file);
            String home = System.getProperty("user.home");
            return home == null ? null : Path.of(home, ".cache", "purefx", "vulkan", file);
        } catch (InvalidPathException | SecurityException ignored) {
            return null;
        }
    }

    /// Returns only complete, compatible Vulkan cache bytes.
    byte[] read() {
        if (path != null) {
            try (var input = Files.newInputStream(path)) {
                byte[] raw = input.readNBytes(LIMIT + 1);
                int size = raw.length - 4;
                if (raw.length <= LIMIT && size >= header.length &&
                        Arrays.equals(header, 0, header.length, raw, 0, header.length)) {
                    var crc = new CRC32();
                    crc.update(raw, 0, size);
                    if ((int) crc.getValue() == ByteBuffer.wrap(raw).getInt(size))
                        return Arrays.copyOf(raw, size);
                }
            } catch (IOException | SecurityException ignored) {
                // Missing or unreadable caches are cold starts.
            }
        }
        return new byte[0];
    }

    /// Whether a cache export is useful.
    boolean enabled() {
        return path != null;
    }

    /// Publishes a complete cache atomically or leaves the old one intact.
    void save(MemorySegment data) {
        if (path == null)
            return;
        var crc = new CRC32();
        crc.update(data.asByteBuffer());
        byte[] raw = ByteBuffer.allocate(Math.toIntExact(data.byteSize()) + 4)
                .put(data.asByteBuffer()).putInt((int) crc.getValue()).array();
        try {
            Path dir = Files.createDirectories(path.toAbsolutePath().getParent());
            Path temp = Files.createTempFile(dir, "pipeline", ".tmp");
            try {
                Files.write(temp, raw);
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | SecurityException ignored) {
            // Cache persistence is optional on read-only filesystems.
        }
    }
}
