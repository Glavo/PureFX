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
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.*;
import org.glavo.purefx.internal.glass.spi.tray.TrayIconImage;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSStructs.box;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// Retained top-down BGRA pixels. CoreGraphics takes an immutable snapshot on presentation.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSPixels implements SoftwarePresentCapability {
    /// Target layer owner.
    private final MacOSSurface surface;

    /// Retained native storage.
    private @Nullable Arena storage;

    /// Pixel bytes.
    private MemorySegment data = NULL;

    /// Dimensions and frame sequence.
    private int width, height;

    /// At most one immutable image may wait for the AppKit thread.
    private MemorySegment pending = NULL;

    /// Lease sequence.
    private long serial;

    /// Exclusive writer guard.
    private boolean leased;

    /// Binds a layer.
    MacOSPixels(MacOSSurface surface) {
        this.surface = surface;
    }

    static void setIcon(MemorySegment target, String selector, TrayIconImage image) {
        try (var a = Arena.ofConfined(); var scope = pool()) {
            var rgba = a.allocateFrom(ValueLayout.JAVA_BYTE, image.rgba8Pixels());
            var data = NULL;
            var provider = NULL;
            var space = NULL;
            try {
                data = (MemorySegment) call("CFDataCreate", NULL, rgba, rgba.byteSize());
                if (data.address() == 0)
                    throw new IllegalStateException("Invalid icon CFData");
                provider = (MemorySegment) call("CGDataProviderCreateWithCFData", data);
                if (provider.address() == 0)
                    throw new IllegalStateException("Invalid icon data provider");
                space = (MemorySegment) call("CGColorSpaceCreateDeviceRGB");
                if (space.address() == 0)
                    throw new IllegalStateException("Invalid icon color space");
                var cg = (MemorySegment) call("CGImageCreate", (long) image.width(), (long) image.height(), 8L, 32L,
                        4L * image.width(), space, 3, provider, NULL, (byte) 0, 0);
                if (cg.address() == 0)
                    throw new IllegalStateException("Invalid CGImage");
                try {
                    var icon = (MemorySegment) msg("ppP", ptr(cls("NSImage"), "alloc"), "initWithCGImage:size:", cg,
                            box(a, image.width(), image.height()));
                    try {
                        send(target, selector, icon);
                    } finally {
                        send(icon, "release");
                    }
                } finally {
                    call("CGImageRelease", cg);
                }
            } finally {
                if (space.address() != 0)
                    call("CGColorSpaceRelease", space);
                if (provider.address() != 0)
                    call("CGDataProviderRelease", provider);
                if (data.address() != 0)
                    call("CFRelease", data);
            }
        }
    }

    /// Acquires one mutable frame.
    @Override
    public synchronized @Nullable SoftwareFrame acquireFrame(int w, int h) {
        if (leased || w <= 0 || h <= 0 || surface.lifecycleState() != SurfaceLifecycleState.ACTIVE)
            return null;
        if (storage == null || w != width || h != height) {
            if (storage != null)
                storage.close();
            storage = Arena.ofShared();
            data = storage.allocate(Math.multiplyExact(4L * w, h), 16);
            width = w;
            height = h;
        }
        leased = true;
        return new Frame(++serial);
    }

    /// One software lease.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Stable frame number.
        private final long id;

        /// Lease state.
        private boolean submitted, closed;

        /// Binds the sequence number.
        Frame(long id) {
            this.id = id;
        }

        /// Writable contiguous rows.
        @Override
        public MemorySegment pixels() {
            return data;
        }

        /// Physical width.
        @Override
        public int width() {
            return width;
        }

        /// Physical height.
        @Override
        public int height() {
            return height;
        }

        /// Bytes per row.
        @Override
        public int strideBytes() {
            return width * 4;
        }

        /// Blue byte first.
        @Override
        public boolean bgraOrder() {
            return true;
        }

        /// Frame sequence.
        @Override
        public long frameID() {
            return id;
        }

        /// CFData copies the mutable bytes before the next lease.
        @Override
        public void present() {
            if (closed || submitted)
                throw new IllegalStateException("Invalid software lease");
            submitted = true;
            var bytes = NULL;
            var provider = NULL;
            var space = NULL;
            try {
                bytes = (MemorySegment) call("CFDataCreate", NULL, data, data.byteSize());
                if (bytes.address() == 0)
                    throw new IllegalStateException("Cannot create CFData");
                provider = (MemorySegment) call("CGDataProviderCreateWithCFData", bytes);
                if (provider.address() == 0)
                    throw new IllegalStateException("Cannot create CGDataProvider");
                space = (MemorySegment) call("CGColorSpaceCreateDeviceRGB");
                if (space.address() == 0)
                    throw new IllegalStateException("Cannot create CGColorSpace");
                var image = (MemorySegment) call("CGImageCreate", (long) width, (long) height, 8L, 32L,
                        (long) strideBytes(),
                        space, 0x2002, provider, NULL, (byte) 0, 0);
                if (image.address() == 0)
                    throw new IllegalStateException("Cannot create CGImage");
                var loop = surface.host.loop;
                if (loop.isPlatformThread())
                    display(image);
                else
                    enqueue(image);
            } finally {
                if (space.address() != 0)
                    call("CGColorSpaceRelease", space);
                if (provider.address() != 0)
                    call("CGDataProviderRelease", provider);
                if (bytes.address() != 0)
                    call("CFRelease", bytes);
            }
        }

        /// Ends exclusive access.
        @Override
        public void close() {
            synchronized (MacOSPixels.this) {
                if (closed)
                    return;
                closed = true;
                leased = false;
                if (surface.lifecycleState() != SurfaceLifecycleState.ACTIVE)
                    release();
            }
        }
    }

    /// Replaces obsolete snapshots when the main thread is busy.
    private synchronized void enqueue(MemorySegment image) {
        if (surface.lifecycleState() != SurfaceLifecycleState.ACTIVE) {
            call("CGImageRelease", image);
            return;
        }
        boolean scheduled = pending.address() != 0;
        if (scheduled)
            call("CGImageRelease", pending);
        pending = image;
        if (!scheduled)
            surface.host.loop.post(this::flush);
    }

    /// Transfers the pending reference to the display operation.
    private synchronized void flush() {
        if (pending.address() == 0)
            return;
        var image = pending;
        pending = NULL;
        display(image);
    }

    /// Layer changes occur on the platform thread.
    private void display(MemorySegment image) {
        try (var scope = pool()) {
            if (surface.lifecycleState() == SurfaceLifecycleState.ACTIVE) {
                var transaction = cls("CATransaction");
                send(transaction, "begin");
                try {
                    set(transaction, "setDisableActions:", true);
                    send(surface.layer, "setContents:", image);
                } finally {
                    send(transaction, "commit");
                }
            }
        } finally {
            call("CGImageRelease", image);
        }
    }

    /// Retires retained storage.
    private void release() {
        if (storage != null)
            storage.close();
        storage = null;
        data = NULL;
    }

    /// Invalidates queued frames and frees unused storage.
    synchronized void clear() {
        if (pending.address() != 0)
            call("CGImageRelease", pending);
        pending = NULL;
        send(surface.layer, "setContents:", NULL);
        if (!leased)
            release();
    }
}
