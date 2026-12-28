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

package org.glavo.purefx.internal.svg;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Unchecked exception raised when SVG XML is malformed, invalid, or exceeds configured safety limits.
@NotNullByDefault
public final class SVGException extends RuntimeException {
    /// One-based source line number, or `-1` when unavailable.
    private final int line;

    /// Zero-based character offset in the input, or `-1` when unavailable.
    private final int offset;

    /// Creates an exception with no positional metadata.
    public SVGException(String message) {
        this(message, -1, -1, null);
    }

    /// Creates an exception wrapping an underlying cause.
    public SVGException(String message, @Nullable Throwable cause) {
        this(message, -1, -1, cause);
    }

    /// Creates an exception annotated with source line and character offset.
    public SVGException(String message, int line, int offset) {
        this(message, line, offset, null);
    }

    /// Creates an exception with full positional and causal details.
    public SVGException(String message, int line, int offset, @Nullable Throwable cause) {
        super(formatMessage(message, line, offset), cause);
        this.line = line;
        this.offset = offset;
    }

    /// Returns the one-based line number where parsing failed, or `-1` if unknown.
    public int line() {
        return line;
    }

    /// Returns the zero-based character offset where parsing failed, or `-1` if unknown.
    public int offset() {
        return offset;
    }

    /// Appends positional metadata when available.
    private static String formatMessage(String message, int line, int offset) {
        if (line > 0 && offset >= 0) {
            return message + " (line " + line + ", offset " + offset + ")";
        }
        if (line > 0) {
            return message + " (line " + line + ")";
        }
        if (offset >= 0) {
            return message + " (offset " + offset + ")";
        }
        return message;
    }
}
