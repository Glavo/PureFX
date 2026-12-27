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

package org.glavo.purefx.internal.font.fx;

import com.sun.javafx.font.FontFallbackInfo;
import com.sun.javafx.font.FontResource;
import com.sun.javafx.font.PGFont;
import com.sun.javafx.font.PrismFontFactory;
import com.sun.javafx.font.PrismFontFile;
import com.sun.javafx.text.GlyphLayout;

import java.io.InputStream;

public final class PureFontFactory extends PrismFontFactory {

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("Pending Phase 1B pure-Java implementation");
    }

    @Override
    protected void registerAllSystemFonts() {
        throw unavailable();
    }

    @Override
    protected PrismFontFile createFontFile(String name, String filename, int index, boolean register,
                                           boolean embedded, boolean copy) {
        throw unavailable();
    }

    @Override
    public GlyphLayout createGlyphLayout() {
        throw unavailable();
    }

    @Override
    public FontFallbackInfo getFallbacks(FontResource primaryResource) {
        throw unavailable();
    }

    @Override
    public PGFont[] loadEmbeddedFont(String name, InputStream stream, float size, boolean register, boolean all) {
        throw unavailable();
    }

    @Override
    public PGFont[] loadEmbeddedFont(String name, String path, float size, boolean register, boolean all) {
        throw unavailable();
    }
}
