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

package org.glavo.purefx.internal.text;

import org.glavo.purefx.internal.font.model.FontResourceID;
import org.glavo.purefx.internal.font.FontFace;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Client-assigned rendering identity and its corresponding immutable face.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontEntry(FontResourceID id, FontFace face, boolean syntheticBold, float syntheticObliqueSkew) {
    /// Uses the face without synthetic styling.
    public FontEntry(FontResourceID id, FontFace face) {
        this(id, face, false, 0);
    }

    /// Requires both the identity and face.
    public FontEntry {
        Objects.requireNonNull(id);
        Objects.requireNonNull(face);
        if (!Float.isFinite(syntheticObliqueSkew))
            throw new IllegalArgumentException("Invalid font skew");
    }
}
