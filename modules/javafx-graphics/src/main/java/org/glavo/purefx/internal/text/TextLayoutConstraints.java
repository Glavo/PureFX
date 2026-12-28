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

import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A positive chunk budget limits each visual line to batches of 4096 UTF-16 units.
/// Infinite measure allows unwrapped text up to that safety limit.
@NotNullByDefault
public record TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
        TextAlign alignment, long revision, int maxLineChunks,
        int maxLines, TextOverflow overflow, Hyphens hyphens,
        @Nullable HyphenationProvider hyphenator, Locale locale, TextBaseline baseline) {
    /// Preserves automatic alignment for existing callers.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
            TextAlign alignment, long revision, int maxLineChunks, int maxLines,
            TextOverflow overflow, Hyphens hyphens, @Nullable HyphenationProvider hyphenator,
            Locale locale) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, hyphens, hyphenator, locale, TextBaseline.AUTO);
    }

    /// Changes the shared baseline for text runs.
    public TextLayoutConstraints withBaseline(TextBaseline value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, hyphens, hyphenator, locale, value);
    }

    /// Uses English as the default language for discretionary hyphenation.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
            TextAlign alignment, long revision, int maxLineChunks, int maxLines,
            TextOverflow overflow, Hyphens hyphens, @Nullable HyphenationProvider hyphenator) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, hyphens, hyphenator, Locale.ENGLISH);
    }

    /// Uses manual soft hyphens and no automatic patterns.
    /// Preserves the original manual-hyphenation default.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
            TextAlign alignment, long revision, int maxLineChunks, int maxLines, TextOverflow overflow) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks, maxLines,
                overflow, Hyphens.MANUAL, null);
    }

    /// Changes only the discretionary break policy.
    public TextLayoutConstraints withHyphens(Hyphens value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, value, hyphenator, locale, baseline);
    }

    /// Uses application patterns in AUTO mode.
    public TextLayoutConstraints withHyphenator(@Nullable HyphenationProvider value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, overflow, hyphens, value, locale, baseline);
    }

    /// Preserves unlimited line layout for existing callers.
    public TextLayoutConstraints(float maxInlineExtent, WritingMode writingMode, TextDirection baseDirection,
            TextAlign alignment, long revision, int maxLineChunks) {
        this(maxInlineExtent, writingMode, baseDirection, alignment, revision, maxLineChunks,
                Integer.MAX_VALUE, TextOverflow.CLIP);
    }

    /// Replaces the number of visible lines without changing the chunk budget.
    public TextLayoutConstraints withMaxLines(int value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, value, overflow, hyphens, hyphenator, locale, baseline);
    }

    /// Sets the policy for the final visible line.
    public TextLayoutConstraints withOverflow(TextOverflow value) {
        return new TextLayoutConstraints(maxInlineExtent, writingMode, baseDirection, alignment, revision,
                maxLineChunks, maxLines, value, hyphens, hyphenator, locale, baseline);
    }

    /// Allows a zero measure for intrinsic sizing.
    public TextLayoutConstraints {
        if (!(maxInlineExtent >= 0) || revision < 0 || maxLineChunks <= 0 || maxLines <= 0) {
            throw new IllegalArgumentException("Invalid layout constraints");
        }
        Objects.requireNonNull(writingMode);
        Objects.requireNonNull(baseDirection);
        Objects.requireNonNull(alignment);
        Objects.requireNonNull(overflow);
        Objects.requireNonNull(hyphens);
        Objects.requireNonNull(locale);
        Objects.requireNonNull(baseline);
    }
}
