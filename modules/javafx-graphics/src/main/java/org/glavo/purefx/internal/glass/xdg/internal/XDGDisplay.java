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

package org.glavo.purefx.internal.glass.xdg.internal;

import org.glavo.purefx.internal.glass.spi.clipboard.ClipboardCapability;
import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.host.WindowDescriptor;
import org.glavo.purefx.internal.glass.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;

/// One connection and its platform-thread dispatch protocol.
@NotNullByDefault
public interface XDGDisplay extends ClipboardCapability, AutoCloseable {
    /// Desktop geometry.
    XDGDisplays topology();

    /// Creates a hidden native window.
    WindowSurface createWindow(WindowDescriptor descriptor);

    int startDrag(DataTransfer data, int actions);

    int keyLockState(int keyCode);

    /// Display descriptor watched by poll.
    int fd();

    /// Drains buffered events, prepares a read and reports whether output needs polling.
    boolean prepare();

    /// Completes or cancels the prepared read.
    void dispatch(boolean readable, boolean writable);

    /// Retires windows before disconnecting.
    @Override
    void close();
}
