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

package org.glavo.purefx.internal.glass.spi.surface;

import org.glavo.purefx.internal.glass.base.geometry.Size;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;
import org.jetbrains.annotations.NotNullByDefault;

/// Top-level surface with owned popup support.
@SuppressWarnings("exports")
@NotNullByDefault
public interface WindowSurface extends Surface {
    /// Changes the host title.
    void setTitle(String title);

    /// Sets the taskbar or application icon where supported. Some hosts share it across all windows.
    default void setWindowIcon(TrayIconImage image) {}

    /// Restores the default application icon where supported.
    default void clearWindowIcon() {}

    /// Requests visibility or hiding.
    void setVisible(boolean visible);

    /// Opens an anchored child in the window's logical coordinates.
    PopupSurface createPopup(PopupAnchor anchor, Size logicalSize);

    default void setEnabled(boolean enabled) {}

    default void setAlwaysOnTop(boolean top) {}

    default void setResizable(boolean value) {}

    default void setAlpha(float alpha) {}

    default void toFront() {}

    default void toBack() {}

    default void setFullscreen(boolean value) {}

    default void setMaximized(boolean value) {}

    default void setMinimized(boolean value) {}

    default void requestFocus() {}

    default void setSizeLimits(int minW, int minH, int maxW, int maxH) {}

    default void setOwner(long handle) {}

    default void setFocusable(boolean value) {}

    default int clientX() {
        return 0;
    }

    default int clientY() {
        return 0;
    }
}
