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

package org.glavo.purefx.internal.glass.xdg.internal.wayland;

import org.glavo.purefx.internal.glass.DesktopScale;
import org.glavo.purefx.internal.glass.base.geometry.*;
import org.glavo.purefx.internal.glass.xdg.internal.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandHost.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Shared wl_surface and xdg_surface lifecycle.
@NotNullByDefault
abstract class WaylandSurface extends XDGSurface {
    /// Display owner.
    final WaylandHost host;

    /// Optional seat text input bound to this surface.
    private final @Nullable WaylandTextInput ime;

    /// Compositor target.
    final MemorySegment surface;

    /// Shell parent.
    final MemorySegment shell;

    /// Surface role.
    MemorySegment role = NULL;

    /// Fractional scaling subscription.
    private MemorySegment fractional = NULL;

    /// Logical destination.
    private MemorySegment viewport = NULL;
    private final WaylandScale scaling;

    /// Outputs currently intersecting the window.
    private final Set<Long> outputs = new HashSet<>();

    /// Preferred logical scale.
    private float preferred;

    /// Last buffer scale committed to wl_surface without wp_viewport.
    private int bufferScale = 1;

    /// Buffer currently in use and its alternate.
    private final List<WaylandSHMBuffer> buffers = new ArrayList<>();

    /// Surface changes not yet committed because both slots were busy.
    private IntDamageRegion waiting = IntDamageRegion.EMPTY;

    /// Size committed on xdg_surface.configure.
    @Nullable
    Size pending;

    /// Whether the shell has acknowledged its first size.
    boolean configured;

    private final Presenter presenter;

    // A snapshot may outlive its wl_surface. Keep only the worker and the outstanding call alive.
    private static final class Presenter implements Executor {
        private final Executor worker;
        private @Nullable CompletableFuture<Void> pending;
        private boolean closed;

        Presenter(Executor worker) {
            this.worker = worker;
        }

        @Override
        public synchronized void execute(Runnable task) {
            if (closed)
                throw new RejectedExecutionException("Closed Wayland surface");
            await();
            pending = CompletableFuture.runAsync(task, worker);
        }

        synchronized void await() {
            if (pending != null) {
                pending.join();
                pending = null;
            }
        }

        synchronized void close() {
            closed = true;
            await();
        }
    }

    @Override
    public Executor presentationExecutor() {
        return presenter;
    }

    final void awaitPresentation() {
        presenter.await();
    }

    final void commit() {
        awaitPresentation();
        host.request(surface, 6);
    }

    /// Allocates the surface before its specific shell role.
    WaylandSurface(WaylandHost host, Size size, float scale) {
        super(host.loop, size, scale);
        this.host = host;
        presenter = new Presenter(host.presentations);
        surface = host.create(host.global("wl_compositor"), 0, "wl_surface");
        ime = WaylandTextInput.create(host, surface);
        host.surfaces.put(surface.address(), this);
        host.listen(surface, (op, args) -> {
            if (op == 0)
                outputs.add(object(args, 0).address());
            if (op == 1)
                outputs.remove(object(args, 0).address());
            if (op == 2 && fractional.address() == 0)
                preferred = number(args, 0);
            rescale();
        });
        var manager = host.global("wp_fractional_scale_manager_v1");
        var viewporter = host.global("wp_viewporter");
        scaling = new WaylandScale(viewporter.address() != 0, manager.address() != 0, host.version(surface) >= 3,
                DesktopScale.override("glass.gtk.uiScale"));
        if (scaling.useViewport()) {
            viewport = host.create(viewporter, 1, "wp_viewport", surface);
        }
        if (scaling.subscribe()) {
            fractional = host.create(manager, 1, "wp_fractional_scale_v1", surface);
            host.listen(fractional, (op, args) -> {
                preferred = number(args, 0) / 120f;
                rescale();
            });
        }
        shell = host.create(host.global("xdg_wm_base"), 2, "xdg_surface", surface);
        host.listen(shell, (op, args) -> {
            awaitPresentation();
            host.request(shell, 4, number(args, 0));
            if (isClosed())
                return;
            configured = true;
            Size next = pending == null ? metrics().logicalSize() : pending;
            pending = null;
            apply(next, metrics().scaleFactor());
        });
    }

    /// Awaits configure only for initial role mapping.
    void configure() {
        host.configure(this);
    }

    /// Prefers compositor-assigned fractional scale to integer output scales.
    void rescale() {
        float factor = preferred;
        if (factor <= 0) {
            factor = 1;
            for (long output : outputs)
                factor = Math.max(factor, host.outputs.getOrDefault(output, 1));
        }
        if (scaling.resolve(factor) != metrics().scaleFactor())
            apply(metrics().logicalSize(), factor);
    }

    private int opacity = 255;

    public final void setAlpha(float alpha) {
        int next = Math.round(Math.clamp(alpha, 0f, 1f) * 255);
        if (opacity != next) {
            opacity = next;
            repaint();
        }
    }

    int decorationHeight() {
        return 0;
    }

    /// Keeps shell and physical extents synchronized.
    void apply(Size size, float factor) {
        awaitPresentation();
        if (viewport.address() != 0) {
            host.request(viewport, 2, Math.max(1, Math.round(size.width())),
                    Math.max(1, Math.round(size.height()) + decorationHeight()));
        }
        updateMetrics(size, scaling.resolve(factor));
    }

    /// Only compositors advertising text-input-v3 provide native composition.
    @Override
    public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == org.glavo.purefx.internal.glass.spi.ime.IMEInputCapability.class)
            return type.cast(ime);
        return super.queryCapability(type);
    }

    /// Wayland WSI family.
    @Override
    public NativeSurfaceKind nativeSurfaceKind() {
        return NativeSurfaceKind.WAYLAND_SURFACE;
    }

    /// Native wl_display.
    @Override
    public long nativeDisplayHandle() {
        return host.display.address();
    }

    /// Native wl_surface.
    @Override
    public long nativeHandle() {
        return surface.address();
    }

    @Override
    public int nativeTopInset() {
        return Math.round(decorationHeight() * metrics().scaleFactor());
    }

    /// Uses a compositor-owned copy only after wl_buffer.release.
    @Override
    protected long presentPixels(MemorySegment pixels, int width, int height, IntDamageRegion damage) {
        if (!configured)
            return 0;
        // A render worker may have queued this frame before the latest xdg_surface.configure.
        // Committing the old extent after acknowledging a maximize can disconnect the client.
        var extent = metrics().physicalSize();
        if (width != extent.width() || height != extent.height())
            return 0;
        boolean integerScale = viewport.address() == 0 && host.version(surface) >= 3;
        int scale = integerScale ? Math.max(1, Math.round(metrics().scaleFactor())) : 1;
        if (integerScale && (width % scale != 0 || height % scale != 0))
            return 0;
        int top = nativeTopInset();
        height += top;
        if (!buffers.isEmpty() && (buffers.getFirst().width != width || buffers.getFirst().height != height
                || buffers.getFirst().captionHeight != top))
            trim();
        @Nullable
        WaylandSHMBuffer free = null;
        for (var b : buffers) {
            b.pending = b.pending.unionBounded(damage);
            if (free == null && !b.busy)
                free = b;
        }
        waiting = waiting.unionBounded(damage);
        if (waiting.isEmpty())
            return 0;
        if (free == null && buffers.size() < 2) {
            free = new WaylandSHMBuffer(host, width, height, () -> {
                if (!waiting.isEmpty() && !isClosed())
                    flushWaiting();
            });
            buffers.add(free);
        }
        if (free == null)
            return 0;
        awaitPresentation();
        long bytes = free.attach(surface, pixels, top, opacity);
        if (integerScale && bufferScale != scale) {
            host.request(surface, 8, scale);
            bufferScale = scale;
        }
        if (host.version(surface) >= 4) {
            if (top > 0)
                host.request(surface, 9, 0, 0, width, top);
            for (var r : waiting.rects())
                host.request(surface, 9, r.x(), r.y() + top, r.width(), r.height());
        } else
            host.request(surface, 2, 0, 0, width, height);
        host.request(surface, 6);
        waiting = IntDamageRegion.EMPTY;
        return bytes;
    }

    /// Changes the pointer shape for the currently entered surface.
    @Override
    protected void cursorChanged(CursorShape shape) {
        host.seat.cursor(this, shape);
    }

    /// An empty input region allows click-through.
    @Override
    protected void inputChanged(@Nullable @Unmodifiable List<Rect> regions) {
        MemorySegment region = NULL;
        if (regions != null) {
            region = host.create(host.global("wl_compositor"), 1, "wl_region");
            for (var r : regions)
                host.request(region, 1, Math.round(r.x()), Math.round(r.y()),
                        Math.round(r.width()), Math.round(r.height()));
        }
        host.request(surface, 5, region);
        host.destroy(region, 0);
        commit();
    }

    /// Releases all client mappings.
    @Override
    protected void trim() {
        waiting = IntDamageRegion.EMPTY;
        for (var buffer : buffers)
            buffer.close();
        buffers.clear();
    }

    /// Releases the role before its parent.
    @Override
    protected void destroy() {
        host.seat.surfaceClosed(this);
        host.data.surfaceClosed(this);
        presenter.close();
        trim();
        if (ime != null)
            ime.close();
        host.surfaces.remove(surface.address());
        host.destroy(fractional, 0);
        host.destroy(viewport, 0);
        destroyShell();
    }

    void destroyShell() {
        host.destroy(role, 0);
        host.destroy(shell, 0);
        host.destroy(surface, 0);
    }
}
