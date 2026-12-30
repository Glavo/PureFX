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

package org.glavo.purefx.shader.emit;

import org.jetbrains.annotations.NotNullByDefault;

/// Target GLSL dialect for desktop OpenGL 3.3 Core or OpenGL ES 3.0.
@NotNullByDefault
@SuppressWarnings("exports")
public enum GLSLProfile {
    /// Desktop OpenGL 3.3 Core (`#version 330 core`) with native dual-source blending.
    GLSL_330,

    /// OpenGL ES 3.0 (`#version 300 es`) with `GL_EXT_blend_func_extended` for dual-source stages.
    ESSL_300,

    /// OpenGL 3.1 and 3.2 with uniform blocks and link-time attribute bindings.
    GLSL_140,

    /// OpenGL 2.1 and 3.0 with individual uniforms.
    GLSL_120,

    /// OpenGL ES 2.0 with individual uniforms.
    ESSL_100;

    boolean legacy() {
        return this == GLSL_120 || this == ESSL_100;
    }
}
