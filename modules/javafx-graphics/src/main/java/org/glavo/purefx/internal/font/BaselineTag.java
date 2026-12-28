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

import org.jetbrains.annotations.*;

/// A four-character OpenType baseline identifier.
@NotNullByDefault
public record BaselineTag(int value) {
    /// Alphabetic baseline.
    public static final BaselineTag ROMAN = of("romn");

    /// Ideographic em-box bottom or left.
    public static final BaselineTag IDEOGRAPHIC = of("ideo");

    /// Ideographic character face bottom or left.
    public static final BaselineTag IDEO_EM_BOTTOM = of("icfb");

    /// Ideographic character face top or right.
    public static final BaselineTag IDEO_EM_TOP = of("icft");

    /// Ideographic em-box top or right.
    public static final BaselineTag IDEO_TOP = of("idtp");

    /// Hanging baseline.
    public static final BaselineTag HANGING = of("hang");

    /// Mathematical axis.
    public static final BaselineTag MATH = of("math");

    /// Requires a printable ASCII tag.
    public BaselineTag {
        TableTag.of(new TableTag(value).toASCII());
    }

    /// Packs a baseline tag, retaining padding spaces.
    public static BaselineTag of(String name) {
        return new BaselineTag(TableTag.of(name).value());
    }

    /// Returns the four-character spelling.
    @Override
    public String toString() {
        return new TableTag(value).toASCII();
    }
}
