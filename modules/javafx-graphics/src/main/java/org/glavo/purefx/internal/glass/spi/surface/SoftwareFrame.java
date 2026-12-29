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

import org.glavo.purefx.internal.glass.base.geometry.IntDamageRegion;
import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// Exclusive writable sRGB frame. Close on the acquiring thread, even if presentation fails.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SoftwareFrame extends AutoCloseable {
    /// Writable top-down four-byte pixels, valid only while this lease is open.
    MemorySegment pixels();

    /// Physical width.
    int width();

    /// Physical height.
    int height();

    /// Byte distance between successive rows.
    int strideBytes();

    /// True for BGRA, false for RGBA.
    boolean bgraOrder();

    /// True when the acquired buffer still contains undamaged pixels from the previous presented frame.
    default boolean retainsPreviousPixels() {
        return false;
    }

    /// Surface-local frame identifier.
    long frameID();

    /// Submits the finished pixels once.
    void present();

    /// Submits once, with null for full damage or an empty rectangle for unchanged pixels.
    default void present(@Nullable IntRect physicalDamage) {
        present();
    }

    /// Submits exact physical writes. Null requests a full frame and empty means unchanged.
    default void present(@Nullable IntDamageRegion physicalDamage) {
        present(physicalDamage == null ? null : physicalDamage.bounds());
    }

    /// Submits a frame whose pixels outside the region are unchanged since acquisition.
    /// A backend may skip restoring those pixels. Null requests a full frame, empty means no writes.
    default void presentExact(@Nullable IntDamageRegion physicalDamage) {
        present(physicalDamage);
    }

    /// Bytes synchronized between buffers during the most recent submission.
    default long lastSyncedBytes() {
        return 0L;
    }

    /// Releases the lease, discarding an unsubmitted frame.
    @Override
    void close();
}
