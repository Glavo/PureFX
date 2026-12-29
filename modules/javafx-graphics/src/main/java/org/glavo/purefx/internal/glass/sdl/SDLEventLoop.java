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

package org.glavo.purefx.internal.glass.sdl;

import com.sun.glass.ui.Application;
import org.glavo.purefx.internal.glass.spi.host.HostEventLoop;
import org.glavo.purefx.internal.glass.spi.internal.PlatformAlarms;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.purefx.internal.glass.sdl.SDL.*;

final class SDLEventLoop implements HostEventLoop {
    private static final int EVENT_SIZE = 128;
    private final SDLPlatformHost host;
    private final Thread owner = Thread.currentThread();
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private final PlatformAlarms alarms = new PlatformAlarms();
    private final int wakeEvent;
    private volatile boolean exiting;
    private boolean signaled;

    SDLEventLoop(SDLPlatformHost host) {
        this.host = host;
        wakeEvent = SDL_RegisterEvents.number(1);
        if (wakeEvent == 0) {
            throw SDL_RegisterEvents.error();
        }
    }

    @Override
    public boolean isPlatformThread() {
        return Thread.currentThread() == owner;
    }

    @Override
    public synchronized void post(Runnable task) {
        if (!exiting) {
            tasks.add(task);
            wakeUp();
        }
    }

    @Override
    public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        return alarms.add(deadlineNanos, task);
    }

    @Override
    public synchronized void wakeUp() {
        if (!isPlatformThread() && !signaled && !exiting) {
            try (Arena arena = Arena.ofConfined()) {
                var event = arena.allocate(EVENT_SIZE, 8);
                event.set(JAVA_INT, 0, wakeEvent);
                signaled = SDL_PushEvent.ok(event);
            }
        }
    }

    @Override
    public synchronized void requestExit() {
        wakeUp();
        exiting = true;
    }

    @Override
    public void runLoop() {
        try {
            runNestedLoop(() -> true);
        } finally {
            requestExit();
            tasks.clear();
            alarms.clear();
        }
    }

    @Override
    public void runNestedLoop(BooleanSupplier running) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment event = arena.allocate(EVENT_SIZE, 8);
            while (!exiting && running.getAsBoolean()) {
                Runnable task = alarms.pollDue(System.nanoTime());
                if (task == null) {
                    task = tasks.poll();
                }
                try {
                    if (task != null) {
                        task.run();
                        if (exiting || !running.getAsBoolean()) {
                            break;
                        }
                    }
                    // Dispatch at most one event per turn so neither queue can starve the other.
                    int timeout = tasks.isEmpty() ? alarms.limitTimeout(-1, System.nanoTime()) : 0;
                    if (SDL_WaitEventTimeout.ok(event, timeout)) {
                        int type = event.get(JAVA_INT, 0);
                        if (type == wakeEvent) {
                            synchronized (this) {
                                signaled = false;
                            }
                        } else {
                            host.dispatch(type, event);
                        }
                    }
                } catch (Throwable failure) {
                    Application.reportException(failure);
                }
            }
        }
    }
}
