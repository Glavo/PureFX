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

package org.glavo.purefx.internal.glass.spi.ime;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional composition service on the platform thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface IMEInputCapability {
    /// Password mode disables composition and learning.
    void setActive(boolean active, IMEInputMode mode);

    /// Whether this connection accepts a bounded snapshot of committed text.
    default boolean needsSurroundingText() {
        return false;
    }

    /// Supplies a document slice and slice-relative UTF-16 selection. Never used for passwords.
    default void updateSurroundingText(String text, int documentOffset, int start, int end) {}

    /// Positions the candidate and composition windows.
    void updateAnchor(IMEAnchor anchor);

    /// Abandons any pending text.
    void cancelComposition();

    /// Replaces the platform event sink.
    void setListener(@Nullable Consumer<IMEEvent> listener);

    /// Applies editing hints when supported by the platform.
    default void setActive(boolean active, IMEInputOptions options) {
        setActive(active, options.mode());
    }
}
