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

import org.jetbrains.annotations.NotNullByDefault;

import java.util.Objects;

/// Coordinates platform events and UI tasks on a shared thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface HostEventLoop {
    /// Whether the caller owns the platform loop.
    boolean isPlatformThread();

    /// Schedules work on the platform thread and wakes it if idle.
    void post(Runnable task);

    /// Schedules a one-shot callback at or after the deadline on [PlatformHost#nanoTime()].
    /// Schedule and cancel on the platform thread. Cancellation before execution suppresses delivery.
    /// Hosts without alarm support ignore the request. Idle loops must not poll periodically.
    default Runnable scheduleAt(long deadlineNanos, Runnable task) {
        Objects.requireNonNull(task);
        return () -> {
        };
    }

    /// Interrupts the current idle wait.
    void wakeUp();

    /// Processes events on the platform thread until exit is requested.
    void runLoop();

    /// Requests termination and wakes the loop.
    void requestExit();

    /// Dispatches until the innermost modal loop is released or the application terminates.
    void runNestedLoop(java.util.function.BooleanSupplier running);
}
