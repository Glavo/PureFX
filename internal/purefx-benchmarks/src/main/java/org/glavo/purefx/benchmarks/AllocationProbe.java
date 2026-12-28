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

package org.glavo.purefx.benchmarks;

import com.sun.management.ThreadMXBean;
import org.glavo.purefx.benchmarks.SoftwareRasterizerBenchmark.Cards;
import org.glavo.purefx.benchmarks.SoftwareRasterizerBenchmark.Frame;
import org.glavo.purefx.benchmarks.SoftwareRasterizerBenchmark.Gradients;
import org.glavo.purefx.benchmarks.SoftwareRasterizerBenchmark.Images;
import org.glavo.purefx.benchmarks.SoftwareRasterizerBenchmark.Partial;
import org.glavo.purefx.benchmarks.SoftwareRasterizerBenchmark.Paths;
import org.glavo.purefx.internal.prism.sw.PureRasterWorkers;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.function.ToIntFunction;

/// Allocation counters for the same frame methods as JMH, without a harness in the measured interval.
public final class AllocationProbe {
    private static final long WARMUP_NANOS = 3_000_000_000L;
    private static volatile int sink;

    private final ThreadMXBean bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
    private final long[] ids = new long[PureRasterWorkers.lanes()];
    private final long[] before = new long[ids.length];
    private final long[] after = new long[ids.length];

    private AllocationProbe() {
        if (bean == null || !bean.isThreadAllocatedMemorySupported()) {
            throw new UnsupportedOperationException("Per-thread allocation counters are unavailable");
        }
        if (!bean.isThreadAllocatedMemoryEnabled()) {
            bean.setThreadAllocatedMemoryEnabled(true);
        }
        ids[0] = Thread.currentThread().threadId();
        int count = 1;
        for (long id : bean.getAllThreadIds()) {
            var info = bean.getThreadInfo(id);
            if (info != null && info.getThreadName().startsWith("PureFX raster ")) {
                ids[count++] = id;
            }
        }
        if (count != ids.length) {
            throw new IllegalStateException("Expected " + (ids.length - 1) + " raster workers, found " + (count - 1));
        }
    }

    public static void main(String[] args) {
        var probe = new AllocationProbe();
        var benchmarks = new SoftwareRasterizerBenchmark();
        System.out.println("Raster lanes including caller: " + probe.ids.length);
        System.out.printf(Locale.ROOT, "%-24s %9s %14s %14s %16s %16s %16s%n", "Workload", "Frames",
                "Caller bytes", "Worker bytes", "Caller B/frame", "Workers B/frame", "Total B/frame");
        probe.measure("cardWall1080p", new Cards(), benchmarks::cardWall1080p);
        probe.measure("caret4K", new Partial(), benchmarks::caret4K);
        probe.measure("control4K", new Partial(), benchmarks::control4K);
        probe.measure("dashedPaths1080p", new Paths(), benchmarks::dashedPaths1080p);
        probe.measure("gradients1080p", new Gradients(), benchmarks::gradients1080p);
        probe.measure("imageAligned", new Images(), benchmarks::imageAligned);
        probe.measure("imageRotated", new Images(), benchmarks::imageRotated);
        probe.measure("imageBicubicReduction", new Images(), benchmarks::imageBicubicReduction);
    }

    private <S extends Frame> void measure(String name, S state, ToIntFunction<S> draw) {
        try {
            // Warm the render path and counter calls, then use a fixed count without polling the clock.
            long start = System.nanoTime();
            int warmed = 0;
            do {
                sample(state, draw, 8);
                warmed += 8;
            } while (warmed < 32 || System.nanoTime() - start < WARMUP_NANOS);
            int frames = Math.max(32, warmed / 2);
            sample(state, draw, frames);

            long caller = after[0] - before[0];
            long workers = 0;
            for (int i = 1; i < ids.length; i++) {
                workers += after[i] - before[i];
            }
            System.out.printf(Locale.ROOT, "%-24s %,9d %,14d %,14d %16.6f %16.6f %16.6f%n",
                    name, frames, caller, workers, (double) caller / frames, (double) workers / frames,
                    (double) (caller + workers) / frames);
        } finally {
            state.dispose();
        }
    }

    private <S extends Frame> void sample(S state, ToIntFunction<S> draw, int frames) {
        // Read the caller last before rendering and first after the synchronous flush.
        for (int i = ids.length - 1; i >= 0; i--)
            before[i] = bean.getThreadAllocatedBytes(ids[i]);
        int result = 0;
        for (int i = 0; i < frames; i++)
            result += draw.applyAsInt(state);
        for (int i = 0; i < ids.length; i++)
            after[i] = bean.getThreadAllocatedBytes(ids[i]);
        sink = result;
        for (int i = 0; i < ids.length; i++) {
            if (before[i] < 0 || after[i] < before[i]) {
                throw new IllegalStateException("Invalid allocation counters for thread " + ids[i]);
            }
        }
    }
}
