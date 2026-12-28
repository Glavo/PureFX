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

package org.glavo.purefx.internal.font.internal.hint;

import org.jetbrains.annotations.NotNullByDefault;
import java.lang.foreign.MemorySegment;
import static org.glavo.purefx.internal.font.internal.Bytes.*;
import static org.glavo.purefx.internal.font.internal.hint.HintFailure.*;

/// Bounded instruction cursor shared by execution, structural checks and branch skipping.
@NotNullByDefault
class ProgramScanner {
    /// Active program and exclusive range.
    MemorySegment code = MemorySegment.NULL;

    /// Start, cursor and end in the borrowed table.
    long start, pc, end;

    /// Remaining execution and scanning work.
    int remaining;

    /// Charges variable work as well as individual instructions.
    final void charge(int cost) {
        check(cost >= 0 && remaining >= cost);
        remaining -= cost;
    }

    /// Reads an unsigned instruction byte.
    final int read() {
        check(pc < end);
        return u8(code, pc++);
    }

    /// Counts and validates a push payload, without consuming the values.
    final int payload(int op) {
        int size = op < 0xb0 ? read() : (op & 7) + 1;
        int width = op == 0x41 || op >= 0xb8 ? 2 : 1;
        check(pc + size * width <= end);
        return size;
    }

    /// Skips one whole instruction including embedded data.
    final int skip() {
        charge(1);
        int op = read();
        if (op == 0x40 || op == 0x41 || (op >= 0xb0 && op < 0xc0)) {
            int bytes = payload(op) * (op == 0x41 || op >= 0xb8 ? 2 : 1);
            pc += bytes;
        }
        return op;
    }

    /// Rejects unmatched conditional blocks and nested definitions before execution.
    final void validate() {
        int level = 0, definition = -1;
        while (pc < end) {
            switch (skip()) {
                case 0x58 -> level++;
                case 0x1b -> check(level > 0);
                case 0x59 -> check(--level >= 0);
                case 0x2c, 0x89 -> {
                    check(definition < 0);
                    definition = level;
                }
                case 0x2d -> {
                    check(level == definition);
                    definition = -1;
                }
                default -> {
                }
            }
        }
        check(level == 0 && definition < 0);
        pc = start;
    }

    /// Finds the matching ELSE or EIF without interpreting push data as opcodes.
    final void branch(boolean allowElse) {
        int level = 0;
        while (true) {
            int op = skip();
            if (op == 0x58)
                level++;
            if (op == 0x59 && level-- == 0 || op == 0x1b && allowElse && level == 0)
                return;
        }
    }

    /// Applies a relative jump measured from the opcode byte.
    final void jump(int offset) {
        long target = pc - 1 + offset;
        check(target >= start && target <= end);
        pc = target;
    }
}
