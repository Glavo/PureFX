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

package org.glavo.purefx.internal.prism.sw;

/// Render-thread state shared by targets from one resource factory.
final class PureSWContext {
    final PathCoverageCache paths = new PathCoverageCache();
    final GlyphMaskCache glyphs = new GlyphMaskCache();
    final GradientCache gradients = new GradientCache();
    final TileBins bins = new TileBins();
    private RasterCommands active;
    private int[] snapshot;

    // A change of destination is a dependency barrier. Later writes cannot
    // overtake commands sampling the previous contents of a render target.
    void activate(RasterCommands commands) {
        if (active != commands) {
            flush();
            active = commands;
        }
    }

    void flush() {
        if (active != null) active.flush();
        active = null;
    }

    int[] snapshot(int[] source) {
        flush();
        if (snapshot == null || snapshot.length < source.length) snapshot = new int[source.length];
        System.arraycopy(source, 0, snapshot, 0, source.length);
        return snapshot;
    }

    void trimScratchMemory() {
        flush();
        paths.clear();
        glyphs.clear();
        gradients.clear();
        bins.clear();
        snapshot = null;
    }
}
