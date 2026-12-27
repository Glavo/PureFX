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

import org.jetbrains.annotations.NotNullByDefault;

/// Atomic object occupying one U+FFFC. The baseline is measured from the block start.
@SuppressWarnings("exports")
@NotNullByDefault
public record InlineEmbed(int id, float inlineSize, float blockSize, float baselineOffset) {
    /// Requires finite dimensions and a baseline inside the object.
    public InlineEmbed {
        if (!Float.isFinite(inlineSize) || !Float.isFinite(blockSize) || !Float.isFinite(baselineOffset)
                || inlineSize < 0 || blockSize < 0 || baselineOffset < 0 || baselineOffset > blockSize) {
            throw new IllegalArgumentException("Invalid inline object geometry");
        }
    }
}
