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

/// Internal non-allocating signal to abandon an invalid program.
@NotNullByDefault
public final class HintFailure extends RuntimeException {
    /// Shared signal without mutable stack traces or suppressed exceptions.
    static final HintFailure INVALID = new HintFailure();

    /// CALL has no function identifier on the operand stack.
    static final HintFailure MISSING_CALL = new HintFailure();

    /// Only shared instances are needed.
    private HintFailure() {
        super(null, null, false, false);
    }

    /// Checks a bytecode precondition.
    static void check(boolean valid) {
        if (!valid)
            throw INVALID;
    }

    /// Checks an operand against a logical length, independent of workspace capacity.
    static int checked(int i, int count) {
        check(i >= 0 && i < count);
        return i;
    }
}
