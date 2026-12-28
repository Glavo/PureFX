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
import java.lang.foreign.MemorySegment;
import org.glavo.purefx.internal.font.FontFace;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.purefx.internal.font.TableTag.*;
import static org.glavo.purefx.internal.font.internal.hint.TrueTypeEngine.Definition;

/// Font-wide definitions shared across sizes and variation instances.
@NotNullByDefault
public final class TrueTypeFontProgram {
    /// Validated maximum profile.
    final TrueTypeLimits limits;

    /// Optional programs and control value tables.
    final @Nullable MemorySegment prep, cvt, cvar;

    /// Definitions preserved from the font program.
    final @Nullable Definition @Unmodifiable [] functions, instructions;

    /// Failed programs permanently disable grid fitting on this face.
    final boolean valid;

    /// Runs fpgm once, in isolation from all size state.
    public TrueTypeFontProgram(FontFace face, TrueTypeLimits limits) {
        this.limits = limits;
        prep = face.tableData(PREP);
        cvt = face.tableData(CVT);
        cvar = face.tableData(CVAR);
        var e = new TrueTypeEngine();
        e.configure(limits, 0);
        e.functions = new Definition[limits.functions()];
        e.axes = face.variationAxes().size();
        e.remaining = TrueTypeLimits.MAX_FPGM_PREP_STEPS;
        @Nullable
        var program = face.tableData(FPGM);
        boolean success = false;
        try {
            if (program != null)
                e.run(program, 0, program.byteSize());
            success = true;
        } catch (HintFailure ignored) {
            // The validated design outline remains usable.
        }
        valid = success;
        functions = e.functions;
        instructions = e.instructions;
    }
}
