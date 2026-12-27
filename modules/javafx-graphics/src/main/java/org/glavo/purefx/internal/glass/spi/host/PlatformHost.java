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

package org.glavo.purefx.internal.glass.spi.host;

import org.glavo.purefx.internal.glass.spi.CapabilityProvider;
import org.glavo.purefx.internal.glass.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;

/// Supplies a platform event loop, clock and window factory.
@SuppressWarnings("exports")
@NotNullByDefault
public interface PlatformHost extends CapabilityProvider, AutoCloseable {
    /// Human-readable backend identifier.
    String name();

    /// Event loop shared by the host's windows.
    HostEventLoop eventLoop();

    /// Creates a window on the platform thread.
    WindowSurface createWindow(WindowDescriptor descriptor);

    /// Monotonic time in the host clock domain.
    long nanoTime();

    /// Releases host resources.
    @Override
    void close();
}
