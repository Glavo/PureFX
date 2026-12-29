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

package org.glavo.purefx.internal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/// Resolves PureFX persistent cache paths under `javafx.cachedir` or `~/.openjfx/purefx/cache`.
@NotNullByDefault
public final class PureFXCache {
    /// Prevents instantiation.
    private PureFXCache() {}

    /// Returns the base PureFX cache directory, or `null` when unavailable or invalid.
    public static @Nullable Path root() {
        try {
            @Nullable
            String cacheDir = System.getProperty("javafx.cachedir");
            if (cacheDir != null && !cacheDir.isBlank()) {
                return Path.of(cacheDir, "purefx");
            }
            @Nullable
            String home = System.getProperty("user.home");
            if (home == null || home.isBlank()) {
                return null;
            }
            return Path.of(home, ".openjfx", "purefx", "cache");
        } catch (InvalidPathException | SecurityException unavailable) {
            return null;
        }
    }

    /// Resolves a cache subdirectory from `property`, falling back to `root()/subdirectory`.
    public static @Nullable Path resolveDirectory(String property, String subdirectory) {
        try {
            @Nullable
            String explicit = System.getProperty(property);
            if (explicit != null && !explicit.isBlank()) {
                return Path.of(explicit);
            }
            @Nullable
            Path base = root();
            return base == null ? null : base.resolve(subdirectory);
        } catch (InvalidPathException | SecurityException unavailable) {
            return null;
        }
    }

    /// Resolves a cache file from `property`, falling back to `root()/subdirectory/fileName`.
    public static @Nullable Path resolveFile(String property, String subdirectory, String fileName) {
        try {
            @Nullable
            String explicit = System.getProperty(property);
            if (explicit != null && !explicit.isBlank()) {
                return Path.of(explicit);
            }
            @Nullable
            Path base = root();
            return base == null ? null : base.resolve(subdirectory).resolve(fileName);
        } catch (InvalidPathException | SecurityException unavailable) {
            return null;
        }
    }
}
