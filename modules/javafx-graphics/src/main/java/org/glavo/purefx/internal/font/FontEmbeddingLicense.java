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

package org.glavo.purefx.internal.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Raw OS/2 embedding flags. Subsetting and embedding are independent checks.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontEmbeddingLicense(int fsType) {
    /// No embedding level bit is set.
    public boolean isInstallable() {
        return (fsType & 15) == 0;
    }

    /// Restricted embedding.
    public boolean isRestrictedLicense() {
        return (fsType & 2) != 0;
    }

    /// Preview and print permission.
    public boolean isPreviewAndPrint() {
        return (fsType & 4) != 0;
    }

    /// Editable embedding.
    public boolean isEditable() {
        return (fsType & 8) != 0;
    }

    /// Subsetting is permitted.
    public boolean isSubsettingAllowed() {
        return (fsType & 256) == 0;
    }

    /// Only bitmaps may be embedded.
    public boolean isBitmapOnly() {
        return (fsType & 512) != 0;
    }

    /// Outline embedding is available at the indicated level.
    public boolean allowsEmbedding() {
        return !isRestrictedLicense() && !isBitmapOnly();
    }
}
