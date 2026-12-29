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

package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.Timer;
import org.glavo.purefx.internal.glass.spi.host.HostEventLoop;

import java.util.concurrent.TimeUnit;

/// A single cancellable native deadline. Quantum can request a resume from a render worker.
final class DesktopTimer extends Timer {
    private final HostEventLoop loop;
    private Runnable task;
    private Runnable cancel;
    private long interval;
    private long nextDeadlineNanos;
    private boolean paused;
    private long generation;
    private long activeTick;

    DesktopTimer(HostEventLoop loop, Runnable task) {
        super(task);
        this.loop = loop;
    }

    @Override
    protected long _start(Runnable task) {
        return _start(task, 16);
    }

    @Override
    protected long _start(Runnable task, int period) {
        this.task = task;
        interval = TimeUnit.MILLISECONDS.toNanos(Math.max(1, period));
        paused = true;
        _resume(1);
        return 1;
    }

    @Override
    public synchronized void stop() {
        long tick = activeTick;
        super.stop();
        if (tick == 0 || loop.isPlatformThread())
            return;

        // Release the timer monitor while waiting so the callback can still pause the timer.
        boolean interrupted = false;
        while (activeTick == tick) {
            try {
                wait();
            } catch (InterruptedException ex) {
                interrupted = true;
            }
        }
        if (interrupted)
            Thread.currentThread().interrupt();
    }

    @Override
    protected void _stop(long timer) {
        _pause(timer);
        task = null;
    }

    @Override
    protected void _pause(long timer) {
        paused = true;
        generation++;
        if (cancel != null) {
            var action = cancel;
            cancel = null;
            if (loop.isPlatformThread())
                action.run();
            else
                loop.post(action);
        }
    }

    @Override
    protected void _resume(long timer) {
        if (!paused)
            return;
        paused = false;
        nextDeadlineNanos = System.nanoTime() + interval;
        long token = ++generation;
        if (loop.isPlatformThread())
            arm(token);
        else
            loop.post(() -> arm(token));
    }

    private synchronized void arm(long token) {
        if (generation == token)
            cancel = loop.scheduleAt(nextDeadlineNanos, () -> tick(token));
    }

    private void tick(long token) {
        Runnable current;
        synchronized (this) {
            if (generation != token)
                return;
            activeTick = token;
            current = task;
            cancel = null;
        }
        try {
            current.run();
        } finally {
            synchronized (this) {
                activeTick = 0;
                notifyAll();
                if (generation == token) {
                    long now = System.nanoTime();
                    long next = nextDeadlineNanos + interval;
                    // Avoid burst catch-up ticks while keeping cadence fixed when callbacks stay within budget.
                    nextDeadlineNanos = next <= now ? now + interval : next;
                    arm(token);
                }
            }
        }
    }
}
