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
public record ImeEvent(ImeEventKind kind, String text, int replaceStartUtf16, int replaceEndUtf16,
                       @Unmodifiable List<ImeCompositionClause> clauses, int selectionStartUtf16, int selectionEndUtf16) {
    /// Snapshots the composition and validates text offsets.
    public ImeEvent {
        Objects.requireNonNull(kind);
        clauses = List.copyOf(clauses);
        if (replaceStartUtf16 < -1 || replaceEndUtf16 < replaceStartUtf16
                || (replaceStartUtf16 == -1 && replaceEndUtf16 != -1)
                || selectionStartUtf16 < 0 || selectionEndUtf16 < selectionStartUtf16 || selectionEndUtf16 > text.length())
            throw new IllegalArgumentException("IME range");
        for (var clause : clauses) {
            if (clause.endUtf16() > text.length()) throw new IllegalArgumentException("Clause exceeds text");
        }
    }
}
