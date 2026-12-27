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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Entry or helper. A null stage denotes a helper and a null result denotes void.
@NotNullByDefault
@SuppressWarnings("exports")
public record ShaderFunction(String name,
        @Nullable ShaderStage stage,
        @Unmodifiable List<Parameter> parameters,
        @Nullable ShaderType returnType,
        @Unmodifiable List<StageInput> inputs,
        @Unmodifiable List<StageOutput> outputs,
        @Unmodifiable List<Stmt> body) {
    /// Takes a snapshot in declaration order.
    public ShaderFunction {
        parameters = List.copyOf(parameters);
        inputs = List.copyOf(inputs);
        outputs = List.copyOf(outputs);
        body = List.copyOf(body);
    }
}
