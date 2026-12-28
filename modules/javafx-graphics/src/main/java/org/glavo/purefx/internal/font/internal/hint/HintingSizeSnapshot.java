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

package org.glavo.purefx.internal.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.purefx.internal.font.model.VariationCoordinates;
import org.glavo.purefx.internal.font.*;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.purefx.internal.font.internal.Bytes.*;
import static org.glavo.purefx.internal.font.internal.hint.TrueTypeEngine.Definition;

/// Immutable result of scaling the CVT and executing prep for one instance, size and policy.
@NotNullByDefault
final class HintingSizeSnapshot {
    /// Device size in 26.6 units and design scale.
    final int size, scale;

    /// Selected behavior.
    final OutlineHinting mode;

    /// Post-prep storage and control values.
    final int @Unmodifiable [] storage, cvt;

    /// Checked function and instruction bodies.
    final @Nullable Definition @Unmodifiable [] functions, instructions;

    /// Persistent graphics defaults.
    final GraphicsState defaults;

    /// Invalid or inhibited sizes bypass hinting.
    final boolean skip;

    /// Normalized instance and full axis count.
    final VariationCoordinates coords;

    /// Includes axes with implicit default coordinates.
    final int axes;

    /// Builds a private workspace and freezes it after successful preparation.
    HintingSizeSnapshot(TrueTypeFontProgram font, FontFace face, int size, OutlineHinting mode) {
        this.size = size;
        this.mode = mode;
        axes = face.variationAxes().size();
        coords = face.variations();
        scale = FixedMath.divFix(size, font.limits.unitsPerEm());
        var e = new TrueTypeEngine();
        e.axes = axes;
        e.coords = coords;
        e.scale = scale;
        e.ppem = (size + 32) >> 6;
        e.functions = font.functions.clone();
        e.instructions = font.instructions.clone();
        e.g.smoothMode = e.g.backwardsCompatibility = mode == OutlineHinting.SMOOTH;
        boolean disabled = true;
        try {
            long bytes = font.cvt == null ? 0 : font.cvt.byteSize();
            require(bytes <= 131072 && (bytes & 1) == 0);
            e.configure(font.limits, (int) bytes / 2);
            if (font.cvt != null) {
                for (int i = 0; i < e.cvtCount; i++)
                    e.cvt[i] = s16(font.cvt, i * 2);
                if (!coords.isDefault() && font.cvar != null)
                    CVARTable.apply(font.cvar, axes, coords, e.cvt);
                for (int i = 0; i < e.cvtCount; i++)
                    e.cvt[i] = FixedMath.scaleFUnit(e.cvt[i], scale);
            }
            e.remaining = TrueTypeLimits.MAX_FPGM_PREP_STEPS;
            if (font.prep != null)
                e.run(font.prep, 0, font.prep.byteSize());
            disabled = (e.g.instructControl & 1) != 0;
        } catch (HintFailure | CorruptFontException ignored) {
            // Cache this failure with the same key as a successful preparation.
        }
        skip = disabled;
        storage = e.storage;
        cvt = e.cvt;
        functions = e.functions;
        instructions = e.instructions;
        defaults = (e.g.instructControl & 2) == 0 ? e.g : new GraphicsState();
        defaults.smoothMode = e.g.smoothMode;
        defaults.backwardsCompatibility = e.g.backwardsCompatibility;
    }
}
