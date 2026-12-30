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

package org.glavo.purefx.internal.prism.sw;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/// A synchronous raster batch. The submitting thread is lane zero.
public final class PureRasterWorkers {
    @FunctionalInterface
    public interface Task {
        void run(int index);
    }

    private static final int LANES = Math.clamp(Integer.getInteger("purefx.sw.threads",
            Math.min(Runtime.getRuntime().availableProcessors(), 4)), 1, 64);
    private static final PureRasterWorkers INSTANCE = new PureRasterWorkers();

    private final Worker[] workers = new Worker[LANES - 1];
    private final AtomicInteger next = new AtomicInteger();
    private final AtomicInteger pending = new AtomicInteger();
    private volatile Thread caller;
    private volatile Throwable failure;
    private Task task;
    private int end;

    private PureRasterWorkers() {
        for (int i = 0; i < workers.length; i++) {
            workers[i] = new Worker(i + 1);
            workers[i].start();
        }
    }

    public static int lanes() {
        return LANES;
    }

    static int currentLane() {
        return Thread.currentThread() instanceof Worker worker ? worker.lane : 0;
    }

    public static void run(int count, Task task) {
        Thread current = Thread.currentThread();
        if (LANES == 1 || count <= 1 || current instanceof Worker || current == INSTANCE.caller) {
            for (int i = 0; i < count; i++)
                task.run(i);
        } else {
            INSTANCE.dispatch(count, task);
        }
    }

    private synchronized void dispatch(int count, Task work) {
        int helpers = Math.min(count - 1, workers.length);
        task = work;
        end = count;
        caller = Thread.currentThread();
        next.set(0);
        pending.set(helpers);
        for (int i = 0; i < helpers; i++) {
            workers[i].ready = true;
            LockSupport.unpark(workers[i]);
        }
        drain();
        boolean interrupted = false;
        while (pending.get() != 0) {
            interrupted |= Thread.interrupted();
            LockSupport.park(this);
        }
        if (interrupted)
            Thread.currentThread().interrupt();
        caller = null;
        task = null;
        Throwable thrown = failure;
        failure = null;
        if (thrown instanceof RuntimeException ex)
            throw ex;
        if (thrown instanceof Error ex)
            throw ex;
        if (thrown != null)
            throw new IllegalStateException(thrown);
    }

    private void drain() {
        try {
            int i;
            while (failure == null && (i = next.getAndIncrement()) < end)
                task.run(i);
        } catch (Throwable ex) {
            failure = ex;
        }
    }

    private final class Worker extends Thread {
        final int lane;
        volatile boolean ready;

        Worker(int lane) {
            super(null, null, "PureFX raster " + lane, 0, false);
            this.lane = lane;
            setDaemon(true);
            setContextClassLoader(null);
        }

        @Override
        public void run() {
            for (;;) {
                while (!ready) {
                    LockSupport.park(this);
                    Thread.interrupted();
                }
                ready = false;
                drain();
                Thread submitter = caller;
                if (pending.decrementAndGet() == 0)
                    LockSupport.unpark(submitter);
            }
        }
    }
}
