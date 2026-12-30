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

package org.glavo.purefx.internal.prism.hal.gl;

/// Selects the shader ABI and the set of required commands from the actual current context.
enum GLProfile {
    GL21("glsl120", false, false),
    GL30("glsl120", false, false),
    GL31("glsl140", true, false),
    GL33("glsl330", true, true),
    ES2("essl100", false, false),
    ES3("essl300", true, true);

    final String shader;
    final boolean uniformBlocks;
    final boolean modern;

    GLProfile(String shader, boolean uniformBlocks, boolean modern) {
        this.shader = shader;
        this.uniformBlocks = uniformBlocks;
        this.modern = modern;
    }

    boolean hasGL3() {
        return this != GL21 && this != ES2;
    }

    static GLProfile select(String version, boolean es) {
        String prefix = "OpenGL ES ";
        if (es == version.startsWith(prefix)) {
            String number = es ? version.substring(prefix.length()) : version;
            if (number.length() >= 3 && number.charAt(1) == '.') {
                int major = Character.digit(number.charAt(0), 10);
                int minor = Character.digit(number.charAt(2), 10);
                if (minor >= 0 && es && major >= 2)
                    return major >= 3 ? ES3 : ES2;
                if (minor >= 0 && !es) {
                    if (major > 3 || major == 3 && minor >= 3)
                        return GL33;
                    if (major == 3 && minor >= 1)
                        return GL31;
                    if (major == 3)
                        return GL30;
                    if (major == 2 && minor >= 1)
                        return GL21;
                }
            }
        }
        throw new UnsupportedOperationException("Expected " + (es ? "OpenGL ES 2.0+" : "OpenGL 2.1+")
                + ", got " + version);
    }
}
