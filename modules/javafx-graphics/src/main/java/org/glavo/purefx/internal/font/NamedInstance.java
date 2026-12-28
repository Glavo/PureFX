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

package org.glavo.purefx.internal.font;

import org.jetbrains.annotations.*;
import java.util.*;

/// Named design position in fvar axis order.
@SuppressWarnings("exports")
@NotNullByDefault
public record NamedInstance(int subfamilyNameID, @Nullable Integer postScriptNameID,
        float @Unmodifiable [] coordinates) {
    /// Copies all coordinates.
    public NamedInstance {
        coordinates = coordinates.clone();
    }

    /// Returns a defensive snapshot.
    @Override
    public float @Unmodifiable [] coordinates() {
        return coordinates.clone();
    }

    /// Compares names and axis values.
    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof NamedInstance n && subfamilyNameID == n.subfamilyNameID
                && Objects.equals(postScriptNameID, n.postScriptNameID) && Arrays.equals(coordinates, n.coordinates);
    }

    /// Hashes the design position and names.
    @Override
    public int hashCode() {
        return Objects.hash(subfamilyNameID, postScriptNameID, Arrays.hashCode(coordinates));
    }
}
