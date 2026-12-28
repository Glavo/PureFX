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
import org.glavo.purefx.internal.font.*;
import org.jetbrains.annotations.Nullable;

/// Bounded per-instance LRU. Hits use primitive keys and allocate no wrappers.
@NotNullByDefault
public final class TrueTypeProgramCache {
    /// Font-wide execution result.
    private final TrueTypeFontProgram program;

    /// Most recently used first.
    private final @Nullable HintingSizeSnapshot[] sizes = new HintingSizeSnapshot[16];

    /// Shares the same definitions across all instances.
    public TrueTypeProgramCache(TrueTypeFontProgram program) {
        this.program = program;
    }

    /// Resolves the size and initializes one caller-owned workspace.
    public synchronized boolean begin(FontFace face, int size, OutlineHinting mode, TrueTypeHintState state) {
        if (!program.valid || size <= 0 || size > 65535 * 64)
            return false;
        if ((program.limits.headFlags() & 8) != 0)
            size = Math.max(64, (size + 32) & ~63);
        int i = 0;
        @Nullable
        HintingSizeSnapshot entry = null;
        while (i < sizes.length) {
            entry = sizes[i];
            if (entry == null || entry.size == size && entry.mode == mode)
                break;
            i++;
        }
        if (i == sizes.length || entry == null) {
            entry = new HintingSizeSnapshot(program, face, size, mode);
            i = Math.min(i, sizes.length - 1);
        }
        System.arraycopy(sizes, 0, sizes, 1, i);
        sizes[0] = entry;
        if (entry.skip)
            return false;
        state.begin(program.limits, entry);
        return true;
    }
}
