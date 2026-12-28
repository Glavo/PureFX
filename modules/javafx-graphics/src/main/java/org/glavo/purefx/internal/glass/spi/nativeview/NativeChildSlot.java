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

package org.glavo.purefx.internal.glass.spi.nativeview;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.util.function.*;

/// Common platform-thread lifetime and engine hooks for a native child.
@NotNullByDefault
@SuppressWarnings("exports")
public abstract class NativeChildSlot implements NativeViewHandle, NativeHandleCapability {
    /// Slot retirement callback.
    private final Consumer<NativeChildSlot> remove;

    /// Active keyboard filter.
    private @Nullable Predicate<HostKeyEvent> keys;

    /// Engine geometry sink.
    private @Nullable Consumer<NativeViewPlacement> listener;

    /// Latest committed geometry.
    private @Nullable NativeViewPlacement last;

    /// Ownership flag.
    private boolean closed;

    /// Registers a retirement callback.
    protected NativeChildSlot(Consumer<NativeChildSlot> remove) {
        this.remove = remove;
    }

    /// Borrowed child handle.
    @Override
    public final long viewID() {
        return nativeHandle();
    }

    /// Only the child handle is exposed.
    @Override
    public final <C> @Nullable C queryCapability(Class<C> type) {
        return !closed && type == NativeHandleCapability.class ? type.cast(this) : null;
    }

    /// Installs the application shortcut filter.
    @Override
    public final void setAcceleratorPreemptor(@Nullable Predicate<HostKeyEvent> value) {
        if (!closed)
            keys = value;
    }

    /// Tests a key before the engine processes it.
    @Override
    public boolean preempt(HostKeyEvent event) {
        return keys != null && keys.test(event);
    }

    /// Replays existing geometry for late attachment.
    @Override
    public final void setPlacementListener(@Nullable Consumer<NativeViewPlacement> value) {
        if (closed)
            return;
        listener = value;
        if (value != null && last != null)
            value.accept(last);
    }

    /// Replays the last committed placement when host window position or visibility changes.
    protected final void replayPlacement() {
        if (!closed && listener != null && last != null)
            listener.accept(last);
    }

    /// Applies geometry only when it changes.
    @Override
    public final void updatePlacement(NativeViewPlacement value) {
        if (closed || value.equals(last))
            return;
        place(value);
        last = value;
        if (listener != null)
            listener.accept(value);
    }

    /// Updates the platform container.
    protected abstract void place(NativeViewPlacement placement);

    /// Requests platform keyboard focus.
    protected abstract void focus();

    /// Ignores stale focus requests.
    @Override
    public final void requestFocus() {
        if (!closed)
            focus();
    }

    /// Destroys platform resources.
    protected abstract void destroySlot();

    /// Releases all hooks and native resources once.
    @Override
    public final void close() {
        if (closed)
            return;
        closed = true;
        listener = null;
        keys = null;
        try {
            remove.accept(this);
        } finally {
            destroySlot();
        }
    }
}
