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

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame rate and maximum number of presentations awaiting completion.
@SuppressWarnings("exports")
@NotNullByDefault
public record FramePacingConfig(FramePacingMode mode, int maxFPS, int maxInFlightFrames) {
    /// Idle until needed, with at most two outstanding frames.
    public static final FramePacingConfig DEFAULT = new FramePacingConfig(FramePacingMode.ON_DEMAND_VSYNC, 0, 2);

    /// Limits queue depth to one or two and requires a positive explicit cap.
    public FramePacingConfig {
        Objects.requireNonNull(mode);
        if (maxInFlightFrames != 1 && maxInFlightFrames != 2) {
            throw new IllegalArgumentException("Expected one or two frames in flight");
        }
        if (mode == FramePacingMode.CAPPED && maxFPS <= 0) {
            throw new IllegalArgumentException("Capped pacing requires a positive rate");
        }
    }
}
