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

package org.glavo.purefx.internal.media.system;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.media.system.MediaSystemABI.*;

/// macOS AudioToolbox {@code AudioQueue} Float32 interleaved audio sink (macOS 10.9+ ARM64 / x86_64).
@SuppressWarnings("restricted")
public final class MacOSAudioSink implements PureAudioSink {
    private static final int BUFFER_COUNT = 4;
    private static final int BUFFER_FRAMES = 2048;
    private static final int FORMAT_LPCM = 0x6C70636D; // 'lpcm'
    private static final int LPCM_FLOAT_PACKED = 1 | 8; // kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked

    private static final AtomicLong IDS = new AtomicLong();
    private static final Map<Long, MacOSAudioSink> LIVE = new ConcurrentHashMap<>();

    private static final class Symbols {
        static final Optional<SymbolLookup> LIB = tryLoadFramework("AudioToolbox");
        static final MemorySegment NEW_OUTPUT = find("AudioQueueNewOutput");
        static final MemorySegment ALLOC_BUF = find("AudioQueueAllocateBuffer");
        static final MemorySegment ENQUEUE_BUF = find("AudioQueueEnqueueBuffer");
        static final MemorySegment START = find("AudioQueueStart");
        static final MemorySegment PAUSE = find("AudioQueuePause");
        static final MemorySegment RESET = find("AudioQueueReset");
        static final MemorySegment STOP = find("AudioQueueStop");
        static final MemorySegment DISPOSE = find("AudioQueueDispose");
        static final MemorySegment CALLBACK = LIB.isPresent()
                ? stub("vppp", MethodHandles.lookup().in(MacOSAudioSink.class), "onBufferDone", Arena.global(), false)
                : NULL;

        private static MemorySegment find(String name) {
            return LIB.flatMap(l -> l.find(name)).orElse(NULL);
        }
    }

    private final long id;
    private final Arena arena;
    private final MemorySegment queue;
    private final int sampleRate;
    private final int channels;
    private final int bufferBytes;
    private final ArrayBlockingQueue<MemorySegment> freeBuffers = new ArrayBlockingQueue<>(BUFFER_COUNT);
    private volatile boolean closed;

    private MacOSAudioSink(long id, Arena arena, MemorySegment queue, int sampleRate, int channels, int bufferBytes) {
        this.id = id;
        this.arena = arena;
        this.queue = queue;
        this.sampleRate = sampleRate;
        this.channels = channels;
        this.bufferBytes = bufferBytes;
    }

    public static Optional<PureAudioSink> open(int sampleRate, int channels) {
        if (!isMacOS() || Symbols.NEW_OUTPUT.address() == 0 || Symbols.CALLBACK.address() == 0) {
            return Optional.empty();
        }
        Arena arena = Arena.ofShared();
        long id = IDS.incrementAndGet();
        try {
            // AudioStreamBasicDescription (40 bytes)
            MemorySegment asbd = arena.allocate(40, 8);
            int bytesPerFrame = channels * 4;
            asbd.set(JAVA_DOUBLE, 0, sampleRate);
            asbd.set(JAVA_INT, 8, FORMAT_LPCM);
            asbd.set(JAVA_INT, 12, LPCM_FLOAT_PACKED);
            asbd.set(JAVA_INT, 16, bytesPerFrame);
            asbd.set(JAVA_INT, 20, 1);
            asbd.set(JAVA_INT, 24, bytesPerFrame);
            asbd.set(JAVA_INT, 28, channels);
            asbd.set(JAVA_INT, 32, 32);

            MemorySegment queuePtr = arena.allocate(ADDRESS);
            int status = (int) call("ipppppip", Symbols.NEW_OUTPUT, asbd, Symbols.CALLBACK,
                    MemorySegment.ofAddress(id), NULL, NULL, 0, queuePtr);
            if (status != 0) {
                arena.close();
                return Optional.empty();
            }
            MemorySegment queue = queuePtr.get(ADDRESS, 0);
            int byteSize = BUFFER_FRAMES * bytesPerFrame;
            MacOSAudioSink sink = new MacOSAudioSink(id, arena, queue, sampleRate, channels, byteSize);
            LIVE.put(id, sink);
            MemorySegment bufPtr = arena.allocate(ADDRESS);
            for (int i = 0; i < BUFFER_COUNT; i++) {
                bufPtr.set(ADDRESS, 0, NULL);
                if ((int) call("ipip", Symbols.ALLOC_BUF, queue, byteSize, bufPtr) == 0) {
                    sink.freeBuffers.offer(bufPtr.get(ADDRESS, 0));
                }
            }
            call("ipp", Symbols.START, queue, NULL);
            return Optional.of(sink);
        } catch (RuntimeException | LinkageError unavailable) {
            LIVE.remove(id);
            arena.close();
            return Optional.empty();
        }
    }

    private static void onBufferDone(MemorySegment userData, MemorySegment queue, MemorySegment buffer) {
        MacOSAudioSink sink = LIVE.get(userData.address());
        if (sink != null && !sink.closed) {
            sink.freeBuffers.offer(buffer);
        }
    }

    @Override
    public void write(float[] interleaved, int offset, int frameCount) {
        int remaining = frameCount;
        int srcFrame = offset / channels;
        while (!closed && remaining > 0) {
            MemorySegment aqBuf;
            try {
                aqBuf = freeBuffers.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (closed)
                return;
            // AudioQueueBuffer: mAudioDataBytesCapacity (0), mAudioData (8), mAudioDataByteSize (16)
            MemorySegment view = aqBuf.reinterpret(32);
            int chunk = Math.min(remaining, BUFFER_FRAMES);
            int bytes = chunk * channels * 4;
            MemorySegment data = view.get(ADDRESS, 8).reinterpret(bufferBytes);
            MemorySegment.copy(interleaved, srcFrame * channels, data, JAVA_FLOAT, 0, chunk * channels);
            view.set(JAVA_INT, 16, bytes);
            call("ippip", Symbols.ENQUEUE_BUF, queue, aqBuf, 0, NULL);
            srcFrame += chunk;
            remaining -= chunk;
        }
    }

    @Override
    public double latencySeconds() {
        return (BUFFER_FRAMES * 2.0) / sampleRate;
    }

    @Override
    public void pause() {
        if (!closed)
            call("ip", Symbols.PAUSE, queue);
    }

    @Override
    public void resume() {
        if (!closed)
            call("ipp", Symbols.START, queue, NULL);
    }

    @Override
    public void flush() {
        if (!closed)
            call("ip", Symbols.RESET, queue);
    }

    @Override
    public synchronized void close() {
        if (closed)
            return;
        closed = true;
        LIVE.remove(id);
        call("ipb", Symbols.STOP, queue, (byte) 1);
        call("ipb", Symbols.DISPOSE, queue, (byte) 1);
        arena.close();
    }
}
