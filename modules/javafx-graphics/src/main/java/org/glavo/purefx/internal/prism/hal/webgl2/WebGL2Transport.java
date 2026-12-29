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

package org.glavo.purefx.internal.prism.hal.webgl2;

/// A single ordered stream. Only readback may wait for a client.
public interface WebGL2Transport {
    boolean connected();

    /// Arrange another paint when the browser has room for a frame.
    default boolean deferFrame(long window) {
        return false;
    }

    void send(byte[] packet);

    /// Submits a batch ending with PRESENT for frame pacing.
    default void present(byte[] packet) {
        send(packet);
    }

    /// Returns packed RGBA rows. Fail promptly on disconnect or timeout.
    byte[] readback(byte[] packet, int requestId, int expectedLength);
}
