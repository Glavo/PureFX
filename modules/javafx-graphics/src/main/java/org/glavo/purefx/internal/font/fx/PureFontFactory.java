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
