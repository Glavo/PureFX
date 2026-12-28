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

package org.glavo.purefx.internal.text;

import org.glavo.purefx.internal.text.unicode.ComplexLineBreakProvider;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Single-thread layout workspace. Results are immutable and independent of later calls.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TextLayoutEngine {
    /// Reused substitution and positioning scratch.
    private final TextShaper shaper = new TextShaper();

    /// Dictionary policy for complex-context scripts.
    private final ComplexLineBreakProvider dictionary;

    /// Uses grapheme-safe fallback for dictionary-based scripts.
    public TextLayoutEngine() {
        this(ComplexLineBreakProvider.NONE);
    }

    /// Installs a dictionary policy without requiring a platform text stack.
    public TextLayoutEngine(ComplexLineBreakProvider dictionary) {
        this.dictionary = Objects.requireNonNull(dictionary);
    }

    /// Shapes the paragraph, wraps at legal stops and positions each visual line.
    public TextLayoutResult layout(TextParagraph paragraph, TextLayoutConstraints constraints) {
        var layout = new ParagraphLayout(paragraph, constraints, shaper, dictionary);
        return new LinePlacer(layout).place();
    }

    /// Includes built-in Southeast Asian word boundaries.
    public static TextLayoutEngine withDefaultDictionaries() {
        return new TextLayoutEngine(org.glavo.purefx.internal.text.unicode.BuiltInComplexLineBreakProvider.INSTANCE);
    }

}
