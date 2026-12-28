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

package org.glavo.purefx.internal.text.unicode;

import org.jetbrains.annotations.NotNullByDefault;

/// UAX #14 line break class before tailoring.
@SuppressWarnings("exports")
@NotNullByDefault
public enum LineBreakClass {
    /// Ambiguous.
    AI,

    /// Aksara.
    AK,

    /// Alphabetic.
    AL,

    /// Aksara Prebase.
    AP,

    /// Aksara Start.
    AS,

    /// Break Both.
    B2,

    /// Break After.
    BA,

    /// Break Before.
    BB,

    /// Mandatory Break.
    BK,

    /// Contingent Break.
    CB,

    /// Conditional Japanese Starter.
    CJ,

    /// Close Punctuation.
    CL,

    /// Combining Mark.
    CM,

    /// Close Parenthesis.
    CP,

    /// Carriage Return.
    CR,

    /// E Base.
    EB,

    /// E Modifier.
    EM,

    /// Exclamation.
    EX,

    /// Glue.
    GL,

    /// H2.
    H2,

    /// H3.
    H3,

    /// Unambiguous Hyphen.
    HH,

    /// Hebrew Letter.
    HL,

    /// Hyphen.
    HY,

    /// Ideographic.
    ID,

    /// Inseparable.
    IN,

    /// Infix Numeric.
    IS,

    /// JL.
    JL,

    /// JT.
    JT,

    /// JV.
    JV,

    /// Line Feed.
    LF,

    /// Next Line.
    NL,

    /// Nonstarter.
    NS,

    /// Numeric.
    NU,

    /// Open Punctuation.
    OP,

    /// Postfix Numeric.
    PO,

    /// Prefix Numeric.
    PR,

    /// Quotation.
    QU,

    /// Regional Indicator.
    RI,

    /// Complex Context.
    SA,

    /// Surrogate.
    SG,

    /// Space.
    SP,

    /// Break Symbols.
    SY,

    /// Virama Final.
    VF,

    /// Virama.
    VI,

    /// Word Joiner.
    WJ,

    /// Unknown.
    XX,

    /// ZWSpace.
    ZW,

    /// ZWJ.
    ZWJ
}
