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

package org.glavo.purefx.internal.media;

import com.sun.media.jfxmedia.control.VideoDataBuffer;
import com.sun.media.jfxmedia.control.VideoFormat;
import com.sun.prism.MediaFrame;
import com.sun.prism.PixelFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/// Pooled direct BGRA_PRE frame satisfying both {@link VideoDataBuffer} and {@link MediaFrame}.
public final class PureVideoBuffer implements VideoDataBuffer, MediaFrame {
    /// Bounded recycling pool for frames of one video dimension.
    public static final class Pool implements AutoCloseable {
        private final int width;
        private final int height;
        private final int stride;
        private final ArrayBlockingQueue<ByteBuffer> free;
        private volatile boolean closed;

        public Pool(int width, int height, int capacity) {
            this.width = width;
            this.height = height;
            this.stride = Math.multiplyExact(width, 4);
            this.free = new ArrayBlockingQueue<>(Math.max(1, capacity));
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public PureVideoBuffer acquire(double timestamp) {
            ByteBuffer storage = closed ? null : free.poll();
            if (storage == null) {
                storage = ByteBuffer.allocateDirect(Math.multiplyExact(stride, height))
                        .order(ByteOrder.nativeOrder());
            } else {
                storage.clear();
            }
            return new PureVideoBuffer(this, storage, width, height, stride, timestamp);
        }

        void recycle(ByteBuffer storage) {
            if (!closed) {
                storage.clear();
                free.offer(storage);
            }
        }

        @Override
        public void close() {
            closed = true;
            free.clear();
        }
    }

    private final Pool pool;
    private final ByteBuffer storage;
    private final int width;
    private final int height;
    private final int stride;
    private final int[] strides;
    private final double timestamp;
    private final AtomicInteger holdCount = new AtomicInteger(1);

    private PureVideoBuffer(Pool pool, ByteBuffer storage, int width, int height, int stride, double timestamp) {
        this.pool = pool;
        this.storage = storage;
        this.width = width;
        this.height = height;
        this.stride = stride;
        this.strides = new int[] { stride };
        this.timestamp = timestamp;
    }

    /// Creates a standalone unpooled BGRA_PRE frame.
    public static PureVideoBuffer allocate(int width, int height, double timestamp) {
        int stride = Math.multiplyExact(width, 4);
        ByteBuffer storage = ByteBuffer.allocateDirect(Math.multiplyExact(stride, height))
                .order(ByteOrder.nativeOrder());
        return new PureVideoBuffer(null, storage, width, height, stride, timestamp);
    }

    /// Writable view of the backing BGRA_PRE memory for decoders.
    public ByteBuffer writableBuffer() {
        return storage.duplicate().clear().order(ByteOrder.nativeOrder());
    }

    @Override
    public ByteBuffer getBufferForPlane(int plane) {
        if (plane != 0) {
            return null;
        }
        return storage.duplicate().position(0).limit(stride * height).order(ByteOrder.nativeOrder());
    }

    @Override
    public double getTimestamp() {
        return timestamp;
    }

    @Override
    public int getWidth() {
        return width;
    }

    @Override
    public int getHeight() {
        return height;
    }

    @Override
    public int getEncodedWidth() {
        return width;
    }

    @Override
    public int getEncodedHeight() {
        return height;
    }

    @Override
    public VideoFormat getFormat() {
        return VideoFormat.BGRA_PRE;
    }

    @Override
    public PixelFormat getPixelFormat() {
        return PixelFormat.BYTE_BGRA_PRE;
    }

    @Override
    public boolean hasAlpha() {
        return true;
    }

    @Override
    public int getPlaneCount() {
        return 1;
    }

    @Override
    public int planeCount() {
        return 1;
    }

    @Override
    public int getStrideForPlane(int planeIndex) {
        return planeIndex == 0 ? stride : 0;
    }

    @Override
    public int strideForPlane(int planeIndex) {
        return planeIndex == 0 ? stride : 0;
    }

    @Override
    public int[] getPlaneStrides() {
        return strides.clone();
    }

    @Override
    public int[] planeStrides() {
        return strides.clone();
    }

    @Override
    public VideoDataBuffer convertToFormat(VideoFormat newFormat) {
        if (newFormat == VideoFormat.BGRA_PRE) {
            holdFrame();
            return this;
        }
        return null;
    }

    @Override
    public MediaFrame convertToFormat(PixelFormat fmt) {
        if (fmt == PixelFormat.BYTE_BGRA_PRE) {
            holdFrame();
            return this;
        }
        if (fmt == PixelFormat.INT_ARGB_PRE && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
            // Memory byte order B,G,R,A equals little-endian 0xAARRGGBB.
            holdFrame();
            return new FormatView(this, PixelFormat.INT_ARGB_PRE);
        }
        return null;
    }

    @Override
    public void setDirty() {
        // Frames are immutable once published.
    }

    @Override
    public void holdFrame() {
        while (true) {
            int current = holdCount.get();
            if (current <= 0) {
                return;
            }
            if (holdCount.compareAndSet(current, current + 1)) {
                return;
            }
        }
    }

    @Override
    public void releaseFrame() {
        while (true) {
            int current = holdCount.get();
            if (current <= 0) {
                return;
            }
            if (holdCount.compareAndSet(current, current - 1)) {
                if (current == 1 && pool != null) {
                    pool.recycle(storage);
                }
                return;
            }
        }
    }

    int holdCountForTest() {
        return holdCount.get();
    }

    private static final class FormatView implements MediaFrame {
        private final PureVideoBuffer delegate;
        private final PixelFormat format;

        FormatView(PureVideoBuffer delegate, PixelFormat format) {
            this.delegate = delegate;
            this.format = format;
        }

        @Override
        public ByteBuffer getBufferForPlane(int plane) {
            return delegate.getBufferForPlane(plane);
        }

        @Override
        public PixelFormat getPixelFormat() {
            return format;
        }

        @Override
        public int getWidth() {
            return delegate.width;
        }

        @Override
        public int getHeight() {
            return delegate.height;
        }

        @Override
        public int getEncodedWidth() {
            return delegate.width;
        }

        @Override
        public int getEncodedHeight() {
            return delegate.height;
        }

        @Override
        public int planeCount() {
            return 1;
        }

        @Override
        public int[] planeStrides() {
            return delegate.planeStrides();
        }

        @Override
        public int strideForPlane(int planeIndex) {
            return delegate.strideForPlane(planeIndex);
        }

        @Override
        public MediaFrame convertToFormat(PixelFormat fmt) {
            return delegate.convertToFormat(fmt);
        }

        @Override
        public void holdFrame() {
            delegate.holdFrame();
        }

        @Override
        public void releaseFrame() {
            delegate.releaseFrame();
        }
    }
}
