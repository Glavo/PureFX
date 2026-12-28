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

package org.glavo.purefx.shader.ir;

import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Uniform descriptor with standard column-major packing.
@NotNullByDefault
@SuppressWarnings("exports")
public record UniformBlock(String name,
        int set,
        int binding,
        int hlslRegister,
        @Unmodifiable List<UniformField> fields) {
    /// Takes a snapshot in declaration order.
    public UniformBlock {
        fields = List.copyOf(fields);
    }

    /// Byte offset from the start of this block.
    public int offsetBytes(int index) {
        java.util.Objects.checkIndex(index, fields.size());
        return layout(index);
    }

    /// Byte size including the trailing alignment gap.
    public int sizeBytes() {
        return layout(fields.size());
    }

    /// Aligns each member independently and the whole block to sixteen bytes.
    private int layout(int index) {
        int cursor = 0;
        for (int i = 0; i <= index; i++) {
            if (i == fields.size())
                return (cursor + 15) & -16;
            ShaderType type = fields.get(i).type();
            int alignment = type.std140Alignment();
            cursor = (cursor + alignment - 1) & -alignment;
            if (i == index)
                return cursor;
            cursor = Math.addExact(cursor, fields.get(i).sizeBytes());
        }
        throw new AssertionError();
    }
}
