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

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Stage output or render target.
@NotNullByDefault
@SuppressWarnings("exports")
public record StageOutput(String name,
        ShaderType type,
        @Nullable ShaderBuiltIn builtIn,
        int location,
        String semanticName,
        int semanticIndex,
        boolean flat,
        boolean perInstance,
        int blendIndex) {
    public StageOutput(String name, ShaderType type, @Nullable ShaderBuiltIn builtIn, int location,
                       String semanticName, int semanticIndex, boolean flat, boolean perInstance) {
        this(name, type, builtIn, location, semanticName, semanticIndex, flat, perInstance, 0);
    }

    public StageOutput {
        if (blendIndex != 0 && (blendIndex != 1 || builtIn != ShaderBuiltIn.FRAG_COLOR || location != 0))
            throw new IllegalArgumentException("Expected secondary fragment color at location zero");
    }
}
