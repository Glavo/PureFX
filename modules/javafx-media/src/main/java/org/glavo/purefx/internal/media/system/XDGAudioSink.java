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
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.util.Optional;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.media.system.MediaSystemABI.*;

/// Linux and FreeBSD audio output sink cascading PulseAudio/PipeWire -> ALSA -> OSS {@code /dev/dsp}.
@SuppressWarnings("restricted")
public final class XDGAudioSink {
    private static final int PA_STREAM_PLAYBACK = 1;
    private static final int PA_SAMPLE_FLOAT32LE = 5;
    private static final int SND_PCM_STREAM_PLAYBACK = 0;
    private static final int SND_PCM_FORMAT_FLOAT_LE = 14;
    private static final int SND_PCM_ACCESS_RW_INTERLEAVED = 3;

    // OSS ioctl constants (Linux/FreeBSD compatible _IOWR('P', ...)).
    private static final int O_WRONLY = 1;
    private static final long SNDCTL_DSP_SETFMT = 0xC0045005L;
    private static final long SNDCTL_DSP_CHANNELS = 0xC0045006L;
    private static final long SNDCTL_DSP_SPEED = 0xC0045002L;
    private static final int AFMT_S16_LE = 0x00000010;

    private XDGAudioSink() {}

    public static Optional<PureAudioSink> open(String requested, int sampleRate, int channels) {
        if (!isLinuxOrBSD()) {
            return Optional.empty();
        }
        if ("auto".equals(requested) || "pulse".equals(requested)) {
            Optional<PureAudioSink> pulse = openPulse(sampleRate, channels);
            if (pulse.isPresent())
                return pulse;
            if ("pulse".equals(requested))
                return Optional.empty();
        }
        if ("auto".equals(requested) || "alsa".equals(requested)) {
            Optional<PureAudioSink> alsa = openAlsa(sampleRate, channels);
            if (alsa.isPresent())
                return alsa;
            if ("alsa".equals(requested))
                return Optional.empty();
        }
        if ("auto".equals(requested) || "oss".equals(requested)) {
            return openOss(sampleRate, channels);
        }
        return Optional.empty();
    }

    private static Optional<PureAudioSink> openPulse(int sampleRate, int channels) {
        Optional<SymbolLookup> libOpt = tryLoadLibrary("libpulse-simple.so.0", "libpulse-simple.so");
        if (libOpt.isEmpty())
            return Optional.empty();
        SymbolLookup lib = libOpt.get();
        Optional<MemorySegment> newFn = lib.find("pa_simple_new");
        Optional<MemorySegment> writeFn = lib.find("pa_simple_write");
        Optional<MemorySegment> latencyFn = lib.find("pa_simple_get_latency");
        Optional<MemorySegment> flushFn = lib.find("pa_simple_flush");
        Optional<MemorySegment> freeFn = lib.find("pa_simple_free");
        if (newFn.isEmpty() || writeFn.isEmpty() || freeFn.isEmpty())
            return Optional.empty();

        Arena arena = Arena.ofShared();
        try {
            MemorySegment spec = arena.allocate(12, 4);
            spec.set(JAVA_INT, 0, PA_SAMPLE_FLOAT32LE);
            spec.set(JAVA_INT, 4, sampleRate);
            spec.set(JAVA_BYTE, 8, (byte) channels);
            MemorySegment err = arena.allocate(JAVA_INT);
            MemorySegment pa = (MemorySegment) call("pppipppppp", newFn.get(),
                    NULL, arena.allocateFrom("PureFX"), PA_STREAM_PLAYBACK, NULL,
                    arena.allocateFrom("Media"), spec, NULL, NULL, err);
            if (pa.address() == 0) {
                arena.close();
                return Optional.empty();
            }
            return Optional.of(new PulseSink(arena, pa, writeFn.get(),
                    latencyFn.orElse(NULL), flushFn.orElse(NULL), freeFn.get(), channels));
        } catch (RuntimeException | LinkageError unavailable) {
            arena.close();
            return Optional.empty();
        }
    }

    private static final class PulseSink implements PureAudioSink {
        private final Arena arena;
        private final MemorySegment pa;
        private final MemorySegment writeFn, latencyFn, flushFn, freeFn;
        private final int channels;
        private final MemorySegment err;
        private volatile boolean closed;

        PulseSink(Arena arena, MemorySegment pa, MemorySegment writeFn,
                MemorySegment latencyFn, MemorySegment flushFn, MemorySegment freeFn, int channels) {
            this.arena = arena;
            this.pa = pa;
            this.writeFn = writeFn;
            this.latencyFn = latencyFn;
            this.flushFn = flushFn;
            this.freeFn = freeFn;
            this.channels = channels;
            this.err = arena.allocate(JAVA_INT);
        }

        @Override
        public synchronized void write(float[] interleaved, int offset, int frameCount) {
            if (closed || frameCount <= 0)
                return;
            int samples = frameCount * channels;
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment buf = callArena.allocate((long) samples * 4L, 4);
                MemorySegment.copy(interleaved, offset, buf, JAVA_FLOAT, 0, samples);
                call("ipplp", writeFn, pa, buf, (long) samples * 4L, err);
            }
        }

        @Override
        public double latencySeconds() {
            if (closed || latencyFn.address() == 0)
                return 0.0;
            long usec = (long) call("lpp", latencyFn, pa, err);
            return usec > 0 ? usec / 1_000_000.0 : 0.0;
        }

        @Override
        public void flush() {
            if (!closed && flushFn.address() != 0)
                call("ipp", flushFn, pa, err);
        }

        @Override
        public synchronized void close() {
            if (closed)
                return;
            closed = true;
            call("vp", freeFn, pa);
            arena.close();
        }
    }

    private static Optional<PureAudioSink> openAlsa(int sampleRate, int channels) {
        Optional<SymbolLookup> libOpt = tryLoadLibrary("libasound.so.2", "libasound.so");
        if (libOpt.isEmpty())
            return Optional.empty();
        SymbolLookup lib = libOpt.get();
        Optional<MemorySegment> openFn = lib.find("snd_pcm_open");
        Optional<MemorySegment> paramsFn = lib.find("snd_pcm_set_params");
        Optional<MemorySegment> writeFn = lib.find("snd_pcm_writei");
        Optional<MemorySegment> recoverFn = lib.find("snd_pcm_recover");
        Optional<MemorySegment> dropFn = lib.find("snd_pcm_drop");
        Optional<MemorySegment> closeFn = lib.find("snd_pcm_close");
        if (openFn.isEmpty() || paramsFn.isEmpty() || writeFn.isEmpty() || closeFn.isEmpty()) {
            return Optional.empty();
        }
        Arena arena = Arena.ofShared();
        try {
            MemorySegment pcmPtr = arena.allocate(ADDRESS);
            int rc = (int) call("ippii", openFn.get(), pcmPtr, arena.allocateFrom("default"), SND_PCM_STREAM_PLAYBACK,
                    0);
            if (rc < 0) {
                arena.close();
                return Optional.empty();
            }
            MemorySegment pcm = pcmPtr.get(ADDRESS, 0);
            rc = (int) call("ipiiiiii", paramsFn.get(), pcm, SND_PCM_FORMAT_FLOAT_LE,
                    SND_PCM_ACCESS_RW_INTERLEAVED, channels, sampleRate, 1, 100_000);
            if (rc < 0) {
                call("ip", closeFn.get(), pcm);
                arena.close();
                return Optional.empty();
            }
            return Optional.of(new AlsaSink(arena, pcm, writeFn.get(),
                    recoverFn.orElse(NULL), dropFn.orElse(NULL), closeFn.get(), channels));
        } catch (RuntimeException | LinkageError unavailable) {
            arena.close();
            return Optional.empty();
        }
    }

    private static final class AlsaSink implements PureAudioSink {
        private final Arena arena;
        private final MemorySegment pcm;
        private final MemorySegment writeFn, recoverFn, dropFn, closeFn;
        private final int channels;
        private volatile boolean closed;

        AlsaSink(Arena arena, MemorySegment pcm, MemorySegment writeFn,
                MemorySegment recoverFn, MemorySegment dropFn, MemorySegment closeFn, int channels) {
            this.arena = arena;
            this.pcm = pcm;
            this.writeFn = writeFn;
            this.recoverFn = recoverFn;
            this.dropFn = dropFn;
            this.closeFn = closeFn;
            this.channels = channels;
        }

        @Override
        public synchronized void write(float[] interleaved, int offset, int frameCount) {
            if (closed || frameCount <= 0)
                return;
            try (Arena callArena = Arena.ofConfined()) {
                int samples = frameCount * channels;
                MemorySegment buf = callArena.allocate((long) samples * 4L, 4);
                MemorySegment.copy(interleaved, offset, buf, JAVA_FLOAT, 0, samples);
                long written = (long) call("lppl", writeFn, pcm, buf, (long) frameCount);
                if (written < 0 && recoverFn.address() != 0) {
                    call("ipii", recoverFn, pcm, (int) written, 1);
                }
            }
        }

        @Override
        public double latencySeconds() {
            return 0.1;
        }

        @Override
        public void flush() {
            if (!closed && dropFn.address() != 0)
                call("ip", dropFn, pcm);
        }

        @Override
        public synchronized void close() {
            if (closed)
                return;
            closed = true;
            if (dropFn.address() != 0)
                call("ip", dropFn, pcm);
            call("ip", closeFn, pcm);
            arena.close();
        }
    }

    private static Optional<PureAudioSink> openOss(int sampleRate, int channels) {
        SymbolLookup libc = Linker.nativeLinker().defaultLookup();
        Optional<MemorySegment> openFn = libc.find("open");
        Optional<MemorySegment> ioctlFn = libc.find("ioctl");
        Optional<MemorySegment> writeFn = libc.find("write");
        Optional<MemorySegment> closeFn = libc.find("close");
        if (openFn.isEmpty() || ioctlFn.isEmpty() || writeFn.isEmpty() || closeFn.isEmpty()) {
            return Optional.empty();
        }
        try (Arena init = Arena.ofConfined()) {
            int fd = (int) call("ipi", openFn.get(), init.allocateFrom("/dev/dsp"), O_WRONLY);
            if (fd < 0)
                return Optional.empty();
            MemorySegment val = init.allocate(JAVA_INT);
            val.set(JAVA_INT, 0, AFMT_S16_LE);
            call("iilp", ioctlFn.get(), fd, SNDCTL_DSP_SETFMT, val);
            val.set(JAVA_INT, 0, channels);
            call("iilp", ioctlFn.get(), fd, SNDCTL_DSP_CHANNELS, val);
            val.set(JAVA_INT, 0, sampleRate);
            call("iilp", ioctlFn.get(), fd, SNDCTL_DSP_SPEED, val);
            return Optional.of(new OssSink(fd, writeFn.get(), closeFn.get(), channels));
        } catch (RuntimeException | LinkageError unavailable) {
            return Optional.empty();
        }
    }

    private static final class OssSink implements PureAudioSink {
        private final int fd;
        private final MemorySegment writeFn, closeFn;
        private final int channels;
        private volatile boolean closed;

        OssSink(int fd, MemorySegment writeFn, MemorySegment closeFn, int channels) {
            this.fd = fd;
            this.writeFn = writeFn;
            this.closeFn = closeFn;
            this.channels = channels;
        }

        @Override
        public synchronized void write(float[] interleaved, int offset, int frameCount) {
            if (closed || frameCount <= 0)
                return;
            int samples = frameCount * channels;
            try (Arena callArena = Arena.ofConfined()) {
                MemorySegment buf = callArena.allocate((long) samples * 2L, 2);
                for (int i = 0; i < samples; i++) {
                    float s = Math.clamp(interleaved[offset + i], -1.0f, 1.0f);
                    buf.set(JAVA_SHORT, i * 2L, (short) Math.round(s * 32767.0f));
                }
                call("lipl", writeFn, fd, buf, (long) samples * 2L);
            }
        }

        @Override
        public double latencySeconds() {
            return 0.05;
        }

        @Override
        public synchronized void close() {
            if (closed)
                return;
            closed = true;
            call("ii", closeFn, fd);
        }
    }
}
