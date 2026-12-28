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
import static org.glavo.purefx.internal.font.internal.Bytes.*;
import static org.glavo.purefx.internal.font.internal.hint.HintFailure.*;

/// Value stack, CVT and storage instructions.
@NotNullByDefault
final class StackAndStorageOps {
    /// No instances.
    private StackAndStorageOps() {}

    /// Transfers a checked inline payload to the operand stack.
    static void push(TrueTypeEngine e, int op) {
        int n = e.payload(op);
        e.charge(n / 16);
        boolean words = op == 0x41 || op >= 0xb8;
        for (int i = 0; i < n; i++) {
            e.push(words ? s16(e.code, e.pc) : u8(e.code, e.pc));
            e.pc += words ? 2 : 1;
        }
    }

    /// Rearranges operands or accesses an indexed size resource.
    static void execute(TrueTypeEngine e, int op) {
        switch (op) {
            case 0x20 -> e.push(e.stack[checked(e.top - 1, e.top)]);
            case 0x21 -> e.pop();
            case 0x22 -> e.top = 0;
            case 0x23 -> {
                int b = e.pop(), a = e.pop();
                e.push(b);
                e.push(a);
            }
            case 0x24 -> e.push(e.top);
            case 0x25, 0x26, 0x8a -> {
                int depth = op == 0x8a ? 3 : e.pop();
                int index = checked(e.top - depth, e.top), value = e.stack[index];
                if (op != 0x25) {
                    e.charge(depth / 16);
                    System.arraycopy(e.stack, index + 1, e.stack, index, depth - 1);
                    e.top--;
                }
                e.push(value);
            }
            case 0x42, 0x44, 0x70 -> {
                int v = e.pop(), index = e.pop();
                if (op == 0x42)
                    e.storage[checked(index, e.limits.storage())] = v;
                else
                    e.cvt[checked(index, e.cvtCount)] = op == 0x70 ? FixedMath.mulFix(v, e.scale) : v;
            }
            case 0x43 -> e.push(e.storage[checked(e.pop(), e.limits.storage())]);
            case 0x45 -> e.push(e.cvt[checked(e.pop(), e.cvtCount)]);
            default -> throw INVALID;
        }
    }
}
