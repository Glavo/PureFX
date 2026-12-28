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

package org.glavo.purefx.internal.prism.hal.webgl2;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/// GPU_BATCH contains a sequence of byte opcodes, big-endian 32-bit values and
/// length-prefixed byte strings. Buffer and texture payloads use little-endian order.
final class WebGL2Batch extends ByteArrayOutputStream {
    static final int GPU_BATCH = 71;
    static final int RESET = 0;
    static final int TEXTURE = 1;
    static final int UPLOAD = 2;
    static final int BUFFER = 3;
    static final int DATA = 4;
    static final int PROGRAM = 5;
    static final int SURFACE = 6;
    static final int DELETE = 7;
    static final int BEGIN = 8;
    static final int END = 9;
    static final int VIEWPORT = 10;
    static final int SCISSOR = 11;
    static final int DISABLE_SCISSOR = 12;
    static final int CLEAR = 13;
    static final int PIPELINE = 14;
    static final int TEXTURE_UNIT = 15;
    static final int UNIFORM = 16;
    static final int DRAW = 17;
    static final int BLIT = 18;
    static final int PRESENT = 19;
    static final int READBACK = 20;

    WebGL2Batch() {
        super(256);
        write(GPU_BATCH);
    }

    void command(int opcode, int... arguments) {
        write(opcode);
        for (int value : arguments)
            integer(value);
    }

    void integer(int value) {
        write(value >>> 24);
        write(value >>> 16);
        write(value >>> 8);
        write(value);
    }

    void string(String value) {
        bytes(value.getBytes(StandardCharsets.UTF_8));
    }

    void bytes(byte[] bytes) {
        integer(bytes.length);
        writeBytes(bytes);
    }
}
