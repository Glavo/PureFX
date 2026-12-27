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

import org.jetbrains.annotations.*;

/// Southeast Asian and Tibetan decomposition and stacking rules.
@NotNullByDefault
final class USEShaper {
    private USEShaper() {}

    static boolean supported(int cp) {
        return cp >= 0xd80 && cp <= 0x109f || cp >= 0x1780 && cp <= 0x17ff
                || cp >= 0xa9e0 && cp <= 0xa9ff || cp >= 0xaa60 && cp <= 0xaa7f;
    }

    static boolean stacker(int cp) {
        return cp == 0x1039 || cp == 0x17d2 || cp == 0xdca;
    }

    static int split(int cp) {
        return switch (cp) {
            case 0xe33 -> 0x0e4d0e32;
            case 0xeb3 -> 0x0ecd0eb2;
            default -> 0;
        };
    }

    /// Thai and Lao leading vowels belong to the next syllable.
    static boolean leadingVowel(int cp) {
        return cp >= 0xe40 && cp <= 0xe44 || cp >= 0xec0 && cp <= 0xec4;
    }
}
