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
import static org.glavo.purefx.internal.font.internal.Bytes.*;

/// Capped workspace limits and scaling policy from maxp and head.
@NotNullByDefault
public record TrueTypeLimits(int unitsPerEm, int headFlags, int twilight, int storage,
        int functions, int instructions, int stack) {
    /// Upper bounds for variable-sized workspace arrays.
    static final int MAX_STACK = 8192, MAX_STORAGE = 8192, MAX_FUNCTION_DEFS = 4096,
            MAX_INSTRUCTION_DEFS = 256, MAX_TWILIGHT_POINTS = 4096;
    /// Maximum nested function invocations.
    static final int MAX_CALL_DEPTH = 32;

    /// Instruction allowance per font or size program.
    static final int MAX_FPGM_PREP_STEPS = 1_000_000;

    /// Shared instruction allowance for a glyph and all its components.
    static final int MAX_GLYPH_STEPS = 100_000;

    /// Uses conservative defaults for abbreviated maximum profiles.
    public static TrueTypeLimits read(MemorySegment maxp, int units, int flags) {
        if (maxp.byteSize() < 32 || word(maxp, 0) != 0x10000)
            return new TrueTypeLimits(units, flags, 32, 64, 64, 16, 256);
        return new TrueTypeLimits(units, flags, Math.min(MAX_TWILIGHT_POINTS, u16(maxp, 16)),
                Math.min(MAX_STORAGE, u16(maxp, 18)), Math.min(MAX_FUNCTION_DEFS, u16(maxp, 20)),
                Math.min(MAX_INSTRUCTION_DEFS, u16(maxp, 22)), Math.clamp(u16(maxp, 24), 256, MAX_STACK));
    }
}
