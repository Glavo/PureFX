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

package org.glavo.purefx.internal.glass.web;

import com.sun.glass.ui.Application;
import org.glavo.purefx.internal.glass.spi.host.HostEventLoop;
import org.glavo.purefx.internal.glass.spi.internal.PlatformAlarms;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

final class WebEventLoop implements HostEventLoop {
    private final Thread thread = Thread.currentThread();
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final PlatformAlarms alarms = new PlatformAlarms();
    private volatile boolean exiting;

    @Override
    public boolean isPlatformThread() {
        return Thread.currentThread() == thread;
    }

    @Override
    public void post(Runnable task) {
        if (!exiting) {
            queue.add(task);
            wakeUp();
        }
    }

    @Override
    public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        return alarms.add(deadlineNanos, task);
    }

    @Override
    public void wakeUp() {
        LockSupport.unpark(thread);
    }

    @Override
    public void runLoop() {
        try {
            runNestedLoop(() -> true);
        } finally {
            queue.clear();
            alarms.clear();
        }
    }

    @Override
    public void requestExit() {
        exiting = true;
        wakeUp();
    }

    @Override
    public void runNestedLoop(BooleanSupplier running) {
        while (!exiting && running.getAsBoolean()) {
            Runnable task = alarms.pollDue(System.nanoTime());
            if (task == null)
                task = queue.poll();
            if (task != null) {
                try {
                    task.run();
                } catch (Throwable failure) {
                    Application.reportException(failure);
                }
                continue;
            }
            long wait = alarms.waitNanos(System.nanoTime());
            if (wait < 0)
                LockSupport.park(this);
            else if (wait > 0)
                LockSupport.parkNanos(this, wait);
            if (Thread.interrupted())
                requestExit();
        }
    }
}
