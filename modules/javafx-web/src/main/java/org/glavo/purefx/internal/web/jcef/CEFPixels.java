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

package org.glavo.purefx.internal.web.jcef;

import java.awt.Rectangle;
import java.nio.ByteBuffer;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import org.glavo.purefx.internal.web.WebViewHostCallbacks;

/// CEF invalidates paint memory when its callback returns. Coalesce dirty rows
/// into one reusable backing store and keep popup pixels separate.
final class CEFPixels {
    private final WebViewHostCallbacks host;
    private ByteBuffer page, popup, composite;
    private int width, height, popupWidth, popupHeight;
    private Rectangle dirty, bounds = new Rectangle();
    private boolean scheduled, visible, closed;

    CEFPixels(WebViewHostCallbacks host) {
        this.host = host;
    }

    synchronized void show(boolean value) {
        visible = value;
        if (!value)
            popup = null;
        invalidate(bounds);
    }

    synchronized void popup(Rectangle area, float scale) {
        invalidate(bounds);
        bounds = new Rectangle(Math.round(area.x * scale), Math.round(area.y * scale),
                Math.round(area.width * scale), Math.round(area.height * scale));
        invalidate(bounds);
    }

    synchronized void paint(boolean overlay, Rectangle[] regions, ByteBuffer source, int w, int h) {
        if (closed || w <= 0 || h <= 0)
            return;
        int size = Math.multiplyExact(Math.multiplyExact(w, h), 4);
        if (overlay) {
            if (popup == null || popup.capacity() != size)
                popup = ByteBuffer.allocateDirect(size);
            popupWidth = w;
            popupHeight = h;
            popup.put(0, source, 0, size);
            invalidate(bounds);
        } else if (page == null || w != width || h != height) {
            width = w;
            height = h;
            page = ByteBuffer.allocateDirect(size);
            composite = null;
            page.put(0, source, 0, size);
            dirty = null;
            invalidate(new Rectangle(w, h));
        } else {
            for (Rectangle region : regions) {
                var area = region.intersection(new Rectangle(w, h));
                if (area.isEmpty())
                    continue;
                for (int y = area.y; y < area.y + area.height; y++) {
                    int offset = (y * w + area.x) * 4;
                    page.put(offset, source, offset, area.width * 4);
                }
                invalidate(area);
            }
        }
    }

    private void invalidate(Rectangle area) {
        var clipped = area.intersection(new Rectangle(width, height));
        if (closed || clipped.isEmpty())
            return;
        dirty = dirty == null ? clipped : dirty.union(clipped);
        if (!scheduled) {
            scheduled = true;
            Platform.runLater(this::publish);
        }
    }

    private synchronized void publish() {
        scheduled = false;
        if (closed || dirty == null)
            return;
        var region = new Rectangle2D(dirty.x, dirty.y, dirty.width, dirty.height);
        dirty = null;
        ByteBuffer frame = page;
        if (visible && popup != null) {
            if (composite == null)
                composite = ByteBuffer.allocateDirect(page.capacity());
            composite.put(0, page, 0, page.capacity());
            var area = new Rectangle(bounds.x, bounds.y, popupWidth, popupHeight)
                    .intersection(new Rectangle(width, height));
            if (!area.isEmpty()) {
                for (int y = area.y; y < area.y + area.height; y++) {
                    int offset = ((y - bounds.y) * popupWidth + area.x - bounds.x) * 4;
                    composite.put((y * width + area.x) * 4, popup, offset, area.width * 4);
                }
            }
            frame = composite;
        }
        host.onFrame(width, height, frame, region);
    }

    synchronized void close() {
        closed = true;
        page = popup = composite = null;
    }
}
