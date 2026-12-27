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

import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Named group of plain file extensions without a leading dot.
@NotNullByDefault
public record FileFilter(String description, @Unmodifiable List<String> extensions) {
    /// Normalizes case and excludes wildcard and path syntax.
    public FileFilter {
        if (description.isBlank() || description.indexOf(0) >= 0 || extensions.isEmpty()) {
            throw new IllegalArgumentException("Empty or invalid file filter");
        }
        extensions = extensions.stream().map(extension -> {
            String suffix = extension.strip().toLowerCase(Locale.ROOT);
            if (!suffix.matches("[a-z0-9][a-z0-9_+-]*(\\.[a-z0-9][a-z0-9_+-]*)*")) {
                throw new IllegalArgumentException("Invalid extension: " + extension);
            }
            return suffix;
        }).distinct().toList();
    }
}
