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

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.Executor;

/// Exposes a borrowed platform identifier for the lifetime of its surface.
@SuppressWarnings("exports")
@NotNullByDefault
public interface NativeHandleCapability {
    /// Returns the opaque native handle without transferring ownership.
    long nativeHandle();

    /// Identifies the platform window-system handle family.
    default NativeSurfaceKind nativeSurfaceKind() {
        return NativeSurfaceKind.UNKNOWN;
    }

    /// Optional connection or display paired with the window, or zero if absent.
    default long nativeDisplayHandle() {
        return 0L;
    }

    default long nativeWindowHandle() {
        return nativeHandle();
    }

    default long nativeViewHandle() {
        return nativeHandle();
    }

    /// Extra physical rows reserved for a client-side caption.
    default int nativeTopInset() {
        return 0;
    }

    /// Returns a worker whose pending presentation is drained before the surface is unmapped or destroyed.
    default @Nullable Executor presentationExecutor() {
        return null;
    }

    /// Captures the identifiers on the Glass thread for borrowed use on the render thread.
    default NativeHandleCapability snapshot() {
        record Snapshot(long nativeHandle, NativeSurfaceKind nativeSurfaceKind, long nativeDisplayHandle,
                long nativeWindowHandle, long nativeViewHandle, int nativeTopInset,
                @Nullable Executor presentationExecutor) implements NativeHandleCapability {}
        return new Snapshot(nativeHandle(), nativeSurfaceKind(), nativeDisplayHandle(),
                nativeWindowHandle(), nativeViewHandle(), nativeTopInset(), presentationExecutor());
    }
}
