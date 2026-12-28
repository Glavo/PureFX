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

import org.glavo.purefx.internal.font.*;
import org.jetbrains.annotations.*;

/// Common line or column reference for runs of different scripts and sizes.
@NotNullByDefault
public enum TextBaseline {
    /// Alphabetic for horizontal lines, central for columns.
    AUTO,

    /// Roman writing line.
    ALPHABETIC,

    /// Ideographic lower or left edge.
    IDEOGRAPHIC,

    /// Hanging writing line.
    HANGING,

    /// Midpoint of the ideographic em box.
    CENTRAL,

    /// Mathematical axis.
    MATHEMATICAL;

    /// Converts a design-space displacement to screen Y or column X.
    float shift(FontFace face, TableTag script, boolean vertical, float scale) {
        if (this == AUTO && !face.hasBaselineTable())
            return 0;
        var target = this == AUTO ? (vertical ? CENTRAL : ALPHABETIC) : this;
        var metrics = face.metrics();
        float center = (metrics.ascent() + metrics.descent()) * .5f;
        float origin = vertical ? center : 0;
        float factor = vertical ? -scale : scale;
        if (face.hasBaselineTable()) {
            String tag = script.toASCII();
            @Nullable
            var base = face.defaultBaseline(tag, vertical);
            if (base != null)
                origin = face.baselineOffset(base, tag, vertical).orElse((int) origin);
            if (target == CENTRAL) {
                var bottom = face.baselineOffset(BaselineTag.IDEOGRAPHIC, tag, vertical);
                var top = face.baselineOffset(BaselineTag.IDEO_TOP, tag, vertical);
                if (bottom.isPresent() && top.isPresent())
                    return ((bottom.getAsInt() + top.getAsInt()) * .5f - origin) * factor;
            } else {
                var coordinate = face.baselineOffset(target.tag(), tag, vertical);
                if (coordinate.isPresent())
                    return (coordinate.getAsInt() - origin) * factor;
            }
            if (this == AUTO)
                return 0;
        }
        float value = switch (target) {
            case IDEOGRAPHIC -> metrics.descent();
            case HANGING -> metrics.ascent() * .8f;
            case CENTRAL -> center;
            case MATHEMATICAL -> metrics.xHeight() * .5f;
            default -> 0;
        };
        return (value - origin) * factor;
    }

    /// Maps noncentral references to OpenType tags.
    private BaselineTag tag() {
        return switch (this) {
            case IDEOGRAPHIC -> BaselineTag.IDEOGRAPHIC;
            case HANGING -> BaselineTag.HANGING;
            case MATHEMATICAL -> BaselineTag.MATH;
            default -> BaselineTag.ROMAN;
        };
    }
}
