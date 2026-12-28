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

package org.glavo.purefx.internal.glass.win32.internal;

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.purefx.internal.glass.win32.internal.Call.*;

/// Per-monitor logical extents anchored at the primary display.
@NotNullByDefault
final class Win32Displays implements DisplayTopologyCapability {
    /// Last complete snapshot.
    private @Unmodifiable List<DisplayInfo> current = List.of();

    /// Pending enumeration.
    private final List<DisplayInfo> pending = new ArrayList<>();

    /// Failure caught at the callback boundary.
    private @Nullable Throwable failure;

    /// Platform-thread subscriber.
    private @Nullable Runnable listener;

    /// Initializes lazily, including on private window stations.
    @Override
    public @Unmodifiable List<DisplayInfo> displays() {
        if (current.isEmpty())
            refresh();
        return current;
    }

    /// Replaces the observer.
    @Override
    public void setListener(@Nullable Runnable listener) {
        this.listener = listener;
    }

    /// Refreshes on display changes.
    @SuppressWarnings("restricted")
    void refresh() {
        pending.clear();
        failure = null;
        try (var arena = Arena.ofConfined()) {
            // Keep the callback signature constant so Native Image can resolve the target at build time.
            var callback = MethodHandles.lookup().findVirtual(Win32Displays.class, "monitor",
                    MethodType.methodType(int.class, MemorySegment.class, MemorySegment.class, MemorySegment.class,
                            long.class));
            var stub = Linker.nativeLinker().upcallStub(MethodHandles.explicitCastArguments(
                    callback.bindTo(this), MONITOR.toMethodType()), MONITOR, arena, WindowsABI.options());
            if (EnumDisplayMonitors.number(NULL, NULL, stub, 0L) == 0)
                throw new IllegalStateException("Monitor enumeration failed", failure);
        } catch (NoSuchMethodException | IllegalAccessException error) {
            throw new AssertionError(error);
        }
        pending.sort(Comparator.comparing(DisplayInfo::primary).reversed());
        if (!pending.isEmpty()) {
            boolean[] placed = new boolean[pending.size()];
            placed[0] = true;
            var queue = new ArrayDeque<Integer>();
            queue.add(0);
            while (!queue.isEmpty()) {
                var base = pending.get(queue.removeFirst());
                var bp = base.physicalBounds();
                var bl = base.logicalBounds();
                for (int j = 1; j < pending.size(); j++) {
                    if (placed[j])
                        continue;
                    var d = pending.get(j);
                    var r = d.physicalBounds();
                    float s = d.scaleFactor();
                    var b = d.logicalBounds();
                    var a = d.logicalWorkArea();
                    boolean overlapY = r.y() < bp.y() + bp.height() && bp.y() < r.y() + r.height();
                    boolean overlapX = r.x() < bp.x() + bp.width() && bp.x() < r.x() + r.width();
                    float x, y;
                    if (overlapY && r.x() == bp.x() + bp.width()) {
                        x = bl.x() + bl.width();
                        y = bl.y() + (r.y() - bp.y()) / s;
                    } else if (overlapY && bp.x() == r.x() + r.width()) {
                        x = bl.x() - b.width();
                        y = bl.y() + (r.y() - bp.y()) / s;
                    } else if (overlapX && r.y() == bp.y() + bp.height()) {
                        x = bl.x() + (r.x() - bp.x()) / s;
                        y = bl.y() + bl.height();
                    } else if (overlapX && bp.y() == r.y() + r.height()) {
                        x = bl.x() + (r.x() - bp.x()) / s;
                        y = bl.y() - b.height();
                    } else {
                        continue;
                    }
                    pending.set(j,
                            new DisplayInfo(d.displayID(), d.name(), false, new Rect(x, y, b.width(), b.height()),
                                    new Rect(x + a.x() - b.x(), y + a.y() - b.y(), a.width(), a.height()), r, s));
                    placed[j] = true;
                    queue.add(j);
                }
            }
            var main = pending.getFirst();
            for (int i = 1; i < pending.size(); i++) {
                if (placed[i])
                    continue;
                var d = pending.get(i);
                var r = d.physicalBounds();
                float x = r.x() >= main.physicalBounds().width() ? main.logicalBounds().width()
                        + (r.x() - main.physicalBounds().width()) / d.scaleFactor() : d.logicalBounds().x();
                float y = r.y() >= main.physicalBounds().height() ? main.logicalBounds().height()
                        + (r.y() - main.physicalBounds().height()) / d.scaleFactor() : d.logicalBounds().y();
                var b = d.logicalBounds();
                var a = d.logicalWorkArea();
                pending.set(i, new DisplayInfo(d.displayID(), d.name(), false, new Rect(x, y, b.width(), b.height()),
                        new Rect(x + a.x() - b.x(), y + a.y() - b.y(), a.width(), a.height()), r, d.scaleFactor()));
            }
        }
        if (current.equals(pending))
            return;
        current = List.copyOf(pending);
        if (listener != null)
            listener.run();
    }

    /// Collects MONITORINFOEXW without unwinding across native frames.
    private int monitor(MemorySegment handle, MemorySegment dc, MemorySegment area, long data) {
        try (var arena = Arena.ofConfined()) {
            var info = arena.allocate(104, 4);
            info.set(JAVA_INT, 0, 104);
            GetMonitorInfoW.check(handle, info);
            float scale = Win32DPI.monitor(handle, arena, 0) / 96f;
            var bounds = rect(info, 4);
            pending.add(new DisplayInfo(handle.address(), info.getString(40, StandardCharsets.UTF_16LE),
                    (info.get(JAVA_INT, 36) & 1) != 0, logical(bounds, scale), logical(rect(info, 20), scale), bounds,
                    scale));
            return 1;
        } catch (Throwable error) {
            failure = error;
            return 0;
        }
    }

    /// Reads a native RECT.
    static IntRect rect(MemorySegment p, int i) {
        int x = p.get(JAVA_INT, i), y = p.get(JAVA_INT, i + 4);
        return new IntRect(x, y, p.get(JAVA_INT, i + 8) - x, p.get(JAVA_INT, i + 12) - y);
    }

    /// Converts monitor metrics before aligning desktop origins.
    private static Rect logical(IntRect r, float s) {
        return new Rect(r.x() / s, r.y() / s, r.width() / s, r.height() / s);
    }

    /// Selects the monitor with the largest logical intersection.
    DisplayInfo target(Rect r) {
        return displays().stream().max(Comparator.comparingDouble(d -> {
            var a = d.logicalBounds().intersect(r);
            return a.width() * a.height();
        })).orElseThrow();
    }
}
