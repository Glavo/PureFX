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

package org.glavo.purefx.internal.glass.macos;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.*;

/// Blocks inside AppKit until input, a scheduled paint or an explicit wakeup.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSEventLoop implements HostEventLoop {
    /// Deadline on the host monotonic clock.
    @NotNullByDefault
    private static final class Task implements Comparable<Task> {
        // System.nanoTime() can return the same deadline for successive runLater calls.
        private static final AtomicLong NEXT_SEQUENCE = new AtomicLong();
        private final long sequence = NEXT_SEQUENCE.getAndIncrement();

        /// Timestamp in the host time domain.
        private final long due;

        /// Platform-thread work.
        private final Runnable body;

        /// Suppresses delivery after cancellation.
        private volatile boolean cancelled;

        /// Captures one scheduled callback.
        Task(long due, Runnable body) {
            this.due = due;
            this.body = Objects.requireNonNull(body);
        }

        /// Orders native waits by monotonic timestamp.
        @Override
        public int compareTo(Task other) {
            int order = Long.compare(due, other.due);
            return order != 0 ? order : Long.compare(sequence, other.sequence);
        }
    }

    /// Owner of all AppKit dispatch.
    private final Thread owner = Thread.currentThread();

    /// Thread-safe scheduled queue.
    private final PriorityBlockingQueue<Task> queue = new PriorityBlockingQueue<>();

    /// Shared application.
    final MemorySegment app;
    private final Consumer<Throwable> report;

    /// One outstanding synthetic wakeup at most.
    private final java.util.concurrent.atomic.AtomicBoolean signaled = new java.util.concurrent.atomic.AtomicBoolean();

    /// Unique tag for synthetic wakeup NSEvents so app-defined events pass through undisturbed.
    private static final short WAKE_SUBTYPE = 0x4F52;

    /// Distinct payload marker for synthetic wakeup NSEvents.
    private static final long WAKE_DATA = 0x4F52_5554_4FL;

    /// AppKit may call back on the owner thread while waiting for an NSEvent.
    private boolean waitingForEvent;

    /// Ends the outer loop.
    private volatile boolean exit;

    /// Initializes on the first thread.
    MacOSEventLoop(MemorySegment app, Consumer<Throwable> report) {
        this.app = app;
        this.report = report;
    }

    /// Reports thread ownership.
    @Override
    public boolean isPlatformThread() {
        return Thread.currentThread() == owner;
    }

    /// Queues a deadline and interrupts the native wait.
    void schedule(long due, Runnable task) {
        if (exit)
            return;
        queue.add(new Task(due, task));
        if (!isPlatformThread() || waitingForEvent)
            wakeUp();
    }

    /// Retained run-loop mode string reused across event loop turns.
    private MemorySegment defaultMode = NULL;

    /// Includes a cancellable alarm in the next AppKit wait.
    @Override
    public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        if (!isPlatformThread())
            throw new IllegalStateException("Expected main thread");
        if (exit)
            return () -> {
            };
        var entry = new Task(deadlineNanos, task);
        queue.add(entry);
        if (waitingForEvent)
            wakeUp();
        return () -> {
            entry.cancelled = true;
            queue.remove(entry);
        };
    }

    /// Skips cancelled entries before computing the AppKit wait.
    private @Nullable Task first() {
        @Nullable
        Task head;
        while ((head = queue.peek()) != null && head.cancelled)
            queue.remove(head);
        return head;
    }

    /// Schedules immediate work.
    @Override
    public void post(Runnable task) {
        schedule(System.nanoTime(), task);
    }

    /// AppKit permits posting events from secondary threads.
    @Override
    public void wakeUp() {
        if (!signaled.compareAndSet(false, true))
            return;
        try (var scope = pool(); var a = Arena.ofConfined()) {
            var event = msg("plPldlpsll", cls("NSEvent"),
                    "otherEventWithType:location:modifierFlags:timestamp:windowNumber:context:subtype:data1:data2:",
                    15L, box(a, 0, 0), 0L, 0d, 0L, NULL, WAKE_SUBTYPE, WAKE_DATA, 0L);
            msg("vpb", app, "postEvent:atStart:", event, (byte) 0);
        }
    }

    /// Processes one native event per turn to avoid starving user input.
    @Override
    public void runLoop() {
        runNestedLoop(() -> true);
        queue.clear();
    }

    @Override
    public void runNestedLoop(java.util.function.BooleanSupplier running) {
        if (!isPlatformThread())
            throw new IllegalStateException("Expected main thread");
        while (!exit && running.getAsBoolean()) {
            try (var scope = pool()) {
                // Reset before draining queued tasks so concurrent posts always enqueue a fresh wake event.
                signaled.set(false);
                @Nullable
                var task = first();
                if (task != null && task.due <= System.nanoTime()) {
                    task = queue.poll();
                    if (task != null && !task.cancelled) {
                        try {
                            task.body.run();
                        } catch (Throwable failure) {
                            report.accept(failure);
                        }
                    }
                }
                if (exit || !running.getAsBoolean())
                    break;
                task = first();
                var date = task == null ? ptr(cls("NSDate"), "distantFuture")
                        : msg("pd", cls("NSDate"), "dateWithTimeIntervalSinceNow:",
                                Math.max(0d, ((double) task.due - System.nanoTime()) * 1e-9));
                if (defaultMode.address() == 0)
                    defaultMode = ptr(str("kCFRunLoopDefaultMode"), "retain");
                MemorySegment event;
                boolean wasWaiting = waitingForEvent;
                waitingForEvent = true;
                try {
                    event = (MemorySegment) msg("plppb", app, "nextEventMatchingMask:untilDate:inMode:dequeue:",
                            -1L, date, defaultMode, (byte) 1);
                } finally {
                    waitingForEvent = wasWaiting;
                }
                if (event.address() != 0) {
                    if (number(event, "type") == 15 && (short) msg("s", event, "subtype") == WAKE_SUBTYPE
                            && number(event, "data1") == WAKE_DATA) {
                        signaled.set(false);
                    } else
                        send(app, "sendEvent:", event);
                }
                send(app, "updateWindows");
            }
        }
    }

    /// Interrupts even an indefinite native wait.
    @Override
    public void requestExit() {
        exit = true;
        wakeUp();
    }
}
