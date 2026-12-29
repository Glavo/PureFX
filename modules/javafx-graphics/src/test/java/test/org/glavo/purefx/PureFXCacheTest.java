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

package test.org.glavo.purefx;

import org.glavo.purefx.internal.PureFXCache;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies unified cache root resolution and override precedence for `PureFXCache`.
@NotNullByDefault
class PureFXCacheTest {
    /// Synthetic system property key for directory override tests.
    private static final String DIR_PROPERTY = "purefx.test.cacheDir";

    /// Synthetic system property key for file override tests.
    private static final String FILE_PROPERTY = "purefx.test.cacheFile";

    /// Default locations live under `~/.openjfx/purefx/cache` when no override properties are set or are blank.
    @Test
    void defaultsUseOpenJfxPureFxCacheDirectory() {
        String prevCacheDir = System.getProperty("javafx.cachedir");
        String prevDir = System.getProperty(DIR_PROPERTY);
        String prevFile = System.getProperty(FILE_PROPERTY);
        try {
            System.clearProperty("javafx.cachedir");
            System.clearProperty(DIR_PROPERTY);
            System.clearProperty(FILE_PROPERTY);
            Path expectedRoot = Path.of(System.getProperty("user.home"), ".openjfx", "purefx", "cache");
            assertEquals(expectedRoot, PureFXCache.root());
            assertEquals(expectedRoot.resolve("dxbc"), PureFXCache.resolveDirectory(DIR_PROPERTY, "dxbc"));
            assertEquals(expectedRoot.resolve("gl-programs"),
                    PureFXCache.resolveDirectory(DIR_PROPERTY, "gl-programs"));
            assertEquals(expectedRoot.resolve("vulkan"), PureFXCache.resolveDirectory(DIR_PROPERTY, "vulkan"));
            assertEquals(expectedRoot.resolve("font").resolve("font-index.bin"),
                    PureFXCache.resolveFile(FILE_PROPERTY, "font", "font-index.bin"));

            System.setProperty("javafx.cachedir", "   ");
            System.setProperty(DIR_PROPERTY, "   ");
            System.setProperty(FILE_PROPERTY, "");
            assertEquals(expectedRoot, PureFXCache.root());
            assertEquals(expectedRoot.resolve("dxbc"), PureFXCache.resolveDirectory(DIR_PROPERTY, "dxbc"));
            assertEquals(expectedRoot.resolve("font").resolve("font-index.bin"),
                    PureFXCache.resolveFile(FILE_PROPERTY, "font", "font-index.bin"));
        } finally {
            restoreProperty("javafx.cachedir", prevCacheDir);
            restoreProperty(DIR_PROPERTY, prevDir);
            restoreProperty(FILE_PROPERTY, prevFile);
        }
    }

    /// Setting `javafx.cachedir` redirects the default root to `<javafx.cachedir>/purefx`.
    @Test
    void javafxCacheDirOverridesDefaultRoot(@TempDir Path tempDir) {
        String prevCacheDir = System.getProperty("javafx.cachedir");
        String prevDir = System.getProperty(DIR_PROPERTY);
        String prevFile = System.getProperty(FILE_PROPERTY);
        try {
            System.setProperty("javafx.cachedir", tempDir.toString());
            System.clearProperty(DIR_PROPERTY);
            System.clearProperty(FILE_PROPERTY);
            Path expectedRoot = tempDir.resolve("purefx");
            assertEquals(expectedRoot, PureFXCache.root());
            assertEquals(expectedRoot.resolve("dxbc"), PureFXCache.resolveDirectory(DIR_PROPERTY, "dxbc"));
            assertEquals(expectedRoot.resolve("gl-programs"),
                    PureFXCache.resolveDirectory(DIR_PROPERTY, "gl-programs"));
            assertEquals(expectedRoot.resolve("vulkan"), PureFXCache.resolveDirectory(DIR_PROPERTY, "vulkan"));
            assertEquals(expectedRoot.resolve("font").resolve("font-index.bin"),
                    PureFXCache.resolveFile(FILE_PROPERTY, "font", "font-index.bin"));
        } finally {
            restoreProperty("javafx.cachedir", prevCacheDir);
            restoreProperty(DIR_PROPERTY, prevDir);
            restoreProperty(FILE_PROPERTY, prevFile);
        }
    }

    /// Explicit subsystem properties take precedence over both `javafx.cachedir` and the default path.
    @Test
    void explicitPropertyOverridesJavafxCacheDirAndDefault(@TempDir Path tempDir) {
        String prevCacheDir = System.getProperty("javafx.cachedir");
        String prevDir = System.getProperty(DIR_PROPERTY);
        String prevFile = System.getProperty(FILE_PROPERTY);
        try {
            Path explicitDir = tempDir.resolve("custom-dir");
            Path explicitFile = tempDir.resolve("custom-file.bin");
            System.setProperty("javafx.cachedir", tempDir.resolve("jfx-cache").toString());
            System.setProperty(DIR_PROPERTY, explicitDir.toString());
            System.setProperty(FILE_PROPERTY, explicitFile.toString());
            assertEquals(explicitDir, PureFXCache.resolveDirectory(DIR_PROPERTY, "dxbc"));
            assertEquals(explicitFile, PureFXCache.resolveFile(FILE_PROPERTY, "font", "font-index.bin"));
        } finally {
            restoreProperty("javafx.cachedir", prevCacheDir);
            restoreProperty(DIR_PROPERTY, prevDir);
            restoreProperty(FILE_PROPERTY, prevFile);
        }
    }

    /// Invalid path characters return `null` instead of throwing.
    @Test
    void invalidPathsReturnNull() {
        String prevCacheDir = System.getProperty("javafx.cachedir");
        String prevDir = System.getProperty(DIR_PROPERTY);
        String prevFile = System.getProperty(FILE_PROPERTY);
        try {
            System.setProperty(DIR_PROPERTY, "bad\0dir");
            System.setProperty(FILE_PROPERTY, "bad\0file");
            assertNull(PureFXCache.resolveDirectory(DIR_PROPERTY, "dxbc"));
            assertNull(PureFXCache.resolveFile(FILE_PROPERTY, "font", "font-index.bin"));

            System.clearProperty(DIR_PROPERTY);
            System.clearProperty(FILE_PROPERTY);
            System.setProperty("javafx.cachedir", "bad\0root");
            assertNull(PureFXCache.root());
            assertNull(PureFXCache.resolveDirectory(DIR_PROPERTY, "dxbc"));
            assertNull(PureFXCache.resolveFile(FILE_PROPERTY, "font", "font-index.bin"));
        } finally {
            restoreProperty("javafx.cachedir", prevCacheDir);
            restoreProperty(DIR_PROPERTY, prevDir);
            restoreProperty(FILE_PROPERTY, prevFile);
        }
    }

    /// Restores or clears a system property modified by a test.
    private static void restoreProperty(String key, @Nullable String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }
}
