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

package org.glavo.purefx.internal.glass.xdg.internal;

import org.glavo.purefx.internal.ffi.UnixABI;
import org.glavo.purefx.internal.glass.spi.internal.PlatformAlarms;
import org.glavo.purefx.internal.glass.spi.host.HostEventLoop;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.ValueLayout.*;

/// Single writer blocked in poll until display traffic, a scheduled frame or an explicit wakeup.
@SuppressWarnings("restricted")
@NotNullByDefault
public final class XDGEventLoop implements HostEventLoop, AutoCloseable {
    /// One-shot callbacks sharing the platform wait.
    private final PlatformAlarms alarms = new PlatformAlarms();

    /// Schedules a cancellable platform-thread deadline.
    @Override
    public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        check();
        if (closed || exiting)
            return () -> {
            };
        // Always called on the platform thread; poll() recomputes timeout() before sleeping.
        return alarms.add(deadlineNanos, task);
    }

    /// XDG LP64 libc contracts.
    static final @Unmodifiable Map<String, String> CALLS = Map.of("pipe", "ip", "fcntl", "iiii", "poll", "ipli",
            "read", "lipl", "write", "lipl", "close", "ii", "getuid", "i");
    /// Writer affinity.
    private final Thread owner = Thread.currentThread();

    /// Cross-thread wakeup storage.
    private final Arena arena = Arena.ofShared();

    /// POSIX calls scoped to this loop.
    private final XDGCall libc;

    /// Poll descriptor and cross-thread signaling descriptor.
    private final int wakeRead, wakeWrite;

    /// At most one byte may be outstanding.
    private final AtomicBoolean signaled = new AtomicBoolean();

    /// Constant payload distinct from the reader's scratch byte.
    private final MemorySegment one = arena.allocateFrom(JAVA_BYTE, (byte) 1);

    /// Pending work in publication order.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();

    /// Whether native dispatch may have a wait in progress.
    private boolean running;

    /// Connected protocol.
    private @Nullable XDGDisplay display;

    /// Failure observer.
    private @Nullable Consumer<Throwable> handler;

    /// Exit latch.
    private volatile boolean exiting;

    /// Prevents writes after descriptor retirement.
    private boolean closed;

    /// Allocates the wake pipe.
    public XDGEventLoop() {
        try {
            libc = XDGCall.libc(CALLS);
            var pair = arena.allocate(8, 4);
            if (!libc.pipe(pair))
                throw new IllegalStateException("Cannot create wake pipe");
            wakeRead = pair.get(JAVA_INT, 0);
            wakeWrite = pair.get(JAVA_INT, 4);
        } catch (RuntimeException | Error failure) {
            arena.close();
            throw failure;
        }
    }

    /// Attaches the successful protocol after automatic selection.
    public void attach(XDGDisplay display) {
        this.display = display;
    }

    /// Replaces the native exception observer.
    public void handler(@Nullable Consumer<Throwable> value) {
        handler = value;
    }

    /// Even a failing observer must not unwind into a C callback.
    public void report(Throwable failure) {
        try {
            if (handler != null)
                handler.accept(failure);
            else
                owner.getUncaughtExceptionHandler().uncaughtException(owner, failure);
        } catch (Throwable ignored) {
            // Last barrier at the native boundary.
        }
    }

    /// Checks the current writer.
    @Override
    public boolean isPlatformThread() {
        return Thread.currentThread() == owner;
    }

    /// Rejects foreign platform operations.
    public void check() {
        if (!isPlatformThread())
            throw new IllegalStateException("Not on the XDG platform thread");
    }

    /// Publishes work before signaling the pipe when called off the platform thread.
    @Override
    public synchronized void post(Runnable task) {
        if (exiting || closed)
            return;
        tasks.add(task);
        if (!isPlatformThread())
            wakeUp();
    }

    /// Coalesces concurrent wakeups until the reader drains the pipe.
    @Override
    public synchronized void wakeUp() {
        if (closed || !signaled.compareAndSet(false, true))
            return;
        while (libc.transfer("write", wakeWrite, one, 1) < 0) {
            if (XDGCall.errno() != UnixABI.current().eintr()) {
                signaled.set(false);
                throw new IllegalStateException("Wake pipe write failed");
            }
        }
    }

    /// Requests an animation callback without arming an idle timer.
    public void schedule(long time, Runnable callback) {
        post(() -> alarms.add(time, callback));
    }

    /// Dispatches work queued before termination.
    @Override
    public synchronized void requestExit() {
        exiting = true;
        wakeUp();
    }

    /// Waits indefinitely unless a presentation is due.
    private int timeout() {
        if (exiting || !tasks.isEmpty())
            return 0;
        return alarms.limitTimeout(-1, System.nanoTime());
    }

    /// Pairs every successful prepare with dispatch, even on interruption or a task wakeup.
    @Override
    public void runLoop() {
        runNestedLoop(() -> true);
    }

    @Override
    public void runNestedLoop(java.util.function.BooleanSupplier active) {
        dispatch(active, false);
    }

    /// Runs one nonblocking iteration while SWT owns the main loop.
    public void dispatchPending() {
        dispatch(() -> true, true);
    }

    private void dispatch(java.util.function.BooleanSupplier active, boolean singlePass) {
        check();
        boolean previous = running;
        var driver = Objects.requireNonNull(display);
        running = true;
        try (var local = Arena.ofConfined()) {
            var poll = UnixABI.current().poll();
            var fds = new PollFDs(local, poll.layout(), 2);
            var scratch = local.allocate(JAVA_BYTE);
            fds.set(0, driver.fd(), poll.input());
            fds.set(1, wakeRead, poll.input());
            while (active.getAsBoolean()) {
                for (int n = 0; n < 256 && active.getAsBoolean(); n++) {
                    @Nullable
                    var task = tasks.poll();
                    if (task == null)
                        break;
                    try {
                        task.run();
                    } catch (Throwable failure) {
                        report(failure);
                    }
                }
                if (exiting) {
                    if (tasks.isEmpty())
                        return;
                    continue;
                }
                for (int n = 0; n < 256 && active.getAsBoolean() && !exiting; n++) {
                    @Nullable
                    var callback = alarms.pollDue(System.nanoTime());
                    if (callback == null)
                        break;
                    try {
                        callback.run();
                    } catch (Throwable failure) {
                        report(failure);
                    }
                }
                if (exiting)
                    continue;
                if (!active.getAsBoolean())
                    break;
                boolean write = driver.prepare();
                int ready = -1, error = 0, events = 0;
                try {
                    fds.events(0, write ? poll.input() | poll.output() : poll.input());
                    ready = libc.poll(fds, !singlePass && active.getAsBoolean() ? timeout() : 0);
                    if (ready < 0)
                        error = XDGCall.errno();
                    else
                        events = fds.revents(0);
                    // A callback may start another loop and consume the same wake byte.
                    if (ready > 0 && (fds.revents(1) & poll.input()) != 0) {
                        while (libc.transfer("read", wakeRead, scratch, 1) < 0) {
                            if (XDGCall.errno() != UnixABI.current().eintr())
                                throw new IllegalStateException("Wake pipe read failed");
                        }
                        signaled.set(false);
                    }
                } finally {
                    driver.dispatch((events & poll.input()) != 0, (events & poll.output()) != 0);
                }
                if (ready < 0 && error != UnixABI.current().eintr())
                    throw new IllegalStateException("poll failed: " + error);
                if ((events & poll.disconnect()) != 0)
                    throw new IllegalStateException("XDG display disconnected");
                if (singlePass)
                    break;
            }
        } finally {
            running = previous;
        }
    }

    /// Closes both descriptors after excluding concurrent writers.
    @Override
    public synchronized void close() {
        check();
        if (closed)
            return;
        closed = exiting = true;
        tasks.clear();
        alarms.clear();
        libc.i("close", wakeRead);
        libc.i("close", wakeWrite);
        arena.close();
    }
}
