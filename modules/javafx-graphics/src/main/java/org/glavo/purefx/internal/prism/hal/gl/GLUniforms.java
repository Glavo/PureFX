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

import java.lang.foreign.Arena;
import java.util.ArrayList;
import java.util.List;

import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Maps active individual uniforms back to the shared parameter buffers on GL 2.1 and ES 2.0.
final class GLUniforms {
    private record Field(int offset, int location, int components, int count) {}

    private static final class Block {
        final List<Field> fields = new ArrayList<>();
        GLBuffer buffer;
        long revision;
    }

    private final Block[] blocks = { new Block(), new Block() };

    GLUniforms(GLBindings gl, int program, int active, Arena arena) {
        var name = arena.allocate(256);
        var size = arena.allocate(JAVA_INT);
        var type = arena.allocate(JAVA_INT);
        for (int i = 0; i < active; i++) {
            gl.getActiveUniform(program, i, size, type, name);
            // GLSLEmitter names parameters p<binding>_<byte offset>_<field>. Skip samplers.
            String id = name.getString(0);
            if (!id.startsWith("p0_") && !id.startsWith("p1_"))
                continue;
            int offset = Integer.parseInt(id, 3, id.indexOf('_', 3), 10);
            int components = switch (type.get(JAVA_INT, 0)) {
                case 0x1404, 0x8B56 -> 0; // GL_INT, GL_BOOL
                case GLBindings.GL_FLOAT -> 1;
                case 0x8B50 -> 2; // GL_FLOAT_VEC2
                case 0x8B51 -> 3; // GL_FLOAT_VEC3
                case 0x8B52 -> 4; // GL_FLOAT_VEC4
                default -> throw new UnsupportedOperationException("Unsupported uniform " + id);
            };
            int location = gl.getUniformLocation(program, name);
            blocks[id.charAt(1) - '0'].fields.add(new Field(offset, location, components, size.get(JAVA_INT, 0)));
        }
    }

    void bind(GLDevice device, int slot, GLBuffer buffer) {
        Block block = blocks[slot];
        var data = buffer.parameters(device);
        if (block.buffer == buffer && block.revision == buffer.revision)
            return;
        for (var field : block.fields) {
            if (field.components == 0) {
                device.gl.uniform1i(field.location, data.get(JAVA_INT, field.offset));
            } else {
                var values = data.asSlice(field.offset, (long) field.components * field.count * Float.BYTES);
                device.gl.uniformFloats(field.components, field.location, field.count, values);
            }
        }
        block.buffer = buffer;
        block.revision = buffer.revision;
    }
}
