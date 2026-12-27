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

package org.glavo.purefx.internal.glass.spi.ime;

import org.jetbrains.annotations.*;
import java.util.Objects;

/// Keyboard purpose and editing hints. Passwords always disable learning hints.
@NotNullByDefault
@SuppressWarnings("exports")
public record ImeInputOptions(ImeInputMode mode, boolean multiline, boolean autocorrect, boolean autocapitalize) {
    /// Normalizes sensitive input regardless of the requested flags.
    public ImeInputOptions {
        if (Objects.requireNonNull(mode) == ImeInputMode.PASSWORD) {
            autocorrect = false;
            autocapitalize = false;
        }
    }

    /// Single-line defaults for the requested purpose.
    public static ImeInputOptions of(ImeInputMode mode) {
        boolean prose = mode == ImeInputMode.TEXT || mode == ImeInputMode.SEARCH;
        return new ImeInputOptions(mode, false, prose, prose);
    }

    /// Changes line handling.
    public ImeInputOptions withMultiline(boolean value) {
        return new ImeInputOptions(mode, value, autocorrect, autocapitalize);
    }

    /// Changes spelling correction.
    public ImeInputOptions withAutocorrect(boolean value) {
        return new ImeInputOptions(mode, multiline, value, autocapitalize);
    }

    /// Changes automatic capitalization.
    public ImeInputOptions withAutocapitalize(boolean value) {
        return new ImeInputOptions(mode, multiline, autocorrect, value);
    }
}
