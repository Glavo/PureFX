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

package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.Cursor;
import com.sun.glass.ui.Pixels;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;

/// The surface owns the native cursor. Retain only the reusable image in Glass.
final class DesktopCursor extends Cursor {
    final int x;
    final int y;
    final TrayIconImage image;

    DesktopCursor(int x, int y, Pixels pixels) {
        super(CURSOR_CUSTOM);
        image = new TrayIconImage(pixels.getWidth(), pixels.getHeight(), DesktopClipboard.straightPixels(pixels, true));
        this.x = Math.clamp(x, 0, image.width() - 1);
        this.y = Math.clamp(y, 0, image.height() - 1);
    }

    @Override
    protected long _createCursor(int x, int y, Pixels pixels) {
        throw new UnsupportedOperationException("Cursor creation belongs to the window surface");
    }
}
