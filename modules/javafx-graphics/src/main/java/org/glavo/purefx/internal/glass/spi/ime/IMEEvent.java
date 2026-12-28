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

package org.glavo.purefx.internal.glass.spi.ime;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Atomic edit. Replacement -1/-1 selects the current selection. Selection offsets are relative to text.
@SuppressWarnings("exports")
@NotNullByDefault
public record IMEEvent(IMEEventKind kind, String text, int replaceStartUTF16, int replaceEndUTF16,
        @Unmodifiable List<IMECompositionClause> clauses, int selectionStartUTF16, int selectionEndUTF16) {
    /// Snapshots the composition and validates text offsets.
    public IMEEvent {
        Objects.requireNonNull(kind);
        clauses = List.copyOf(clauses);
        if (replaceStartUTF16 < -1 || replaceEndUTF16 < replaceStartUTF16
                || (replaceStartUTF16 == -1 && replaceEndUTF16 != -1)
                || selectionStartUTF16 < 0 || selectionEndUTF16 < selectionStartUTF16
                || selectionEndUTF16 > text.length())
            throw new IllegalArgumentException("IME range");
        for (var clause : clauses) {
            if (clause.endUTF16() > text.length())
                throw new IllegalArgumentException("Clause exceeds text");
        }
    }
}
