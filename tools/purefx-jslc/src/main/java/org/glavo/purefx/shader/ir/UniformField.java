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

import org.jetbrains.annotations.NotNullByDefault;

/// Named member in declaration order.
@NotNullByDefault
@SuppressWarnings("exports")
public record UniformField(String name, ShaderType type, int arrayLength) {
    public UniformField(String name, ShaderType type) {
        this(name, type, 0);
    }

    public UniformField {
        if (arrayLength < 0 || arrayLength > 0 && type != ShaderType.VEC4) {
            throw new IllegalArgumentException("Expected a float4 uniform array");
        }
    }

    public int sizeBytes() {
        return Math.multiplyExact(type.std140Size(), Math.max(1, arrayLength));
    }

    public String suffix() {
        return arrayLength == 0 ? "" : "[" + arrayLength + "]";
    }
}
