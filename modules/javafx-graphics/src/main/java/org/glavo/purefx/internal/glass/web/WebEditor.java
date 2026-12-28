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

package org.glavo.purefx.internal.glass.web;

import org.glavo.purefx.internal.glass.spi.ime.*;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

final class WebEditor implements IMEInputCapability {
    private final WebWindowSurface window;
    private Consumer<IMEEvent> listener;
    private boolean active;
    private IMEAnchor anchor;

    WebEditor(WebWindowSurface window) {
        this.window = window;
    }

    @Override public void setListener(Consumer<IMEEvent> listener) { this.listener = listener; }

    @Override
    public void setActive(boolean value, IMEInputMode mode) {
        active = value;
        if (active)
            synchronize();
    }

    @Override
    public void updateAnchor(IMEAnchor value) {
        anchor = value;
        synchronize();
    }

    void synchronize() {
        if (anchor != null && active && window.host.focused == window) {
            var caret = anchor.caretLogical();
            window.host.sessions.control(Map.of("type", "anchor", "id", window.id,
                    "x", window.screenBounds().x() + caret.x(), "y", window.screenBounds().y() + caret.y()));
        }
    }

    @Override
    public void cancelComposition() {
        window.host.sessions.control(Map.of("type", "cancel", "id", window.id));
    }

    void compose(IMEEventKind kind, String text) {
        if (active && listener != null && window.host.focused == window)
            listener.accept(new IMEEvent(kind, text, -1, -1, List.of(), text.length(), text.length()));
    }
}
