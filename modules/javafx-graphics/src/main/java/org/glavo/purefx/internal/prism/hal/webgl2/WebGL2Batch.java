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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/// GPU_BATCH contains a sequence of byte opcodes, big-endian 32-bit values and
/// length-prefixed byte strings. Buffer and texture payloads use little-endian order.
final class WebGL2Batch {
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

    private byte[] buf;
    private int count;

    WebGL2Batch() {
        this(4096);
    }

    WebGL2Batch(int initialCapacity) {
        buf = new byte[Math.max(64, initialCapacity)];
        buf[count++] = GPU_BATCH;
    }

    private void ensureCapacity(int additional) {
        int needed = count + additional;
        if (needed > buf.length) {
            int grown = buf.length << 1;
            if (grown < needed)
                grown = needed;
            buf = Arrays.copyOf(buf, grown);
        }
    }

    void write(int b) {
        ensureCapacity(1);
        buf[count++] = (byte) b;
    }

    void write(byte[] src, int off, int len) {
        ensureCapacity(len);
        System.arraycopy(src, off, buf, count, len);
        count += len;
    }

    void writeBytes(byte[] src) {
        write(src, 0, src.length);
    }

    int size() {
        return count;
    }

    byte[] toByteArray() {
        return Arrays.copyOf(buf, count);
    }

    void command(int opcode) {
        ensureCapacity(1);
        buf[count++] = (byte) opcode;
    }

    void command(int opcode, int a) {
        ensureCapacity(5);
        buf[count++] = (byte) opcode;
        putIntUnchecked(a);
    }

    void command(int opcode, int a, int b) {
        ensureCapacity(9);
        buf[count++] = (byte) opcode;
        putIntUnchecked(a);
        putIntUnchecked(b);
    }

    void command(int opcode, int a, int b, int c) {
        ensureCapacity(13);
        buf[count++] = (byte) opcode;
        putIntUnchecked(a);
        putIntUnchecked(b);
        putIntUnchecked(c);
    }

    void command(int opcode, int a, int b, int c, int d) {
        ensureCapacity(17);
        buf[count++] = (byte) opcode;
        putIntUnchecked(a);
        putIntUnchecked(b);
        putIntUnchecked(c);
        putIntUnchecked(d);
    }

    void command(int opcode, int a, int b, int c, int d, int e) {
        ensureCapacity(21);
        buf[count++] = (byte) opcode;
        putIntUnchecked(a);
        putIntUnchecked(b);
        putIntUnchecked(c);
        putIntUnchecked(d);
        putIntUnchecked(e);
    }

    void command(int opcode, int a, int b, int c, int d, int e, int f) {
        ensureCapacity(25);
        buf[count++] = (byte) opcode;
        putIntUnchecked(a);
        putIntUnchecked(b);
        putIntUnchecked(c);
        putIntUnchecked(d);
        putIntUnchecked(e);
        putIntUnchecked(f);
    }

    void command(int opcode, int[] arguments) {
        ensureCapacity(1 + arguments.length * 4);
        buf[count++] = (byte) opcode;
        for (int value : arguments)
            putIntUnchecked(value);
    }

    void integer(int value) {
        ensureCapacity(4);
        putIntUnchecked(value);
    }

    private void putIntUnchecked(int value) {
        int i = count;
        buf[i] = (byte) (value >>> 24);
        buf[i + 1] = (byte) (value >>> 16);
        buf[i + 2] = (byte) (value >>> 8);
        buf[i + 3] = (byte) value;
        count = i + 4;
    }

    void string(String value) {
        bytes(value.getBytes(StandardCharsets.UTF_8));
    }

    void bytes(byte[] bytes) {
        integer(bytes.length);
        writeBytes(bytes);
    }
}
