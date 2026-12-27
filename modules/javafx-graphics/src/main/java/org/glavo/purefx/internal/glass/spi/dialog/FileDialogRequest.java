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

package org.glavo.purefx.internal.glass.spi.dialog;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable selection options with optional directory and suggested file name.
@NotNullByDefault
public record FileDialogRequest(FileDialogMode mode, String title, @Nullable Path initialDirectory,
                                @Nullable String defaultFileName, @Unmodifiable List<FileFilter> filters) {
    /// Rejects embedded nulls in native strings.
    public FileDialogRequest {
        Objects.requireNonNull(mode);
        if (title.indexOf(0) >= 0 || defaultFileName != null && defaultFileName.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid dialog text");
        }
        filters = List.copyOf(filters);
    }

    /// Selects one existing file.
    public static FileDialogRequest open(String title, FileFilter... filters) {
        return new FileDialogRequest(FileDialogMode.OPEN_FILE, title, null, null, List.of(filters));
    }

    /// Selects a save destination.
    public static FileDialogRequest save(String title, String name, FileFilter... filters) {
        return new FileDialogRequest(FileDialogMode.SAVE_FILE, title, null, name, List.of(filters));
    }
}
