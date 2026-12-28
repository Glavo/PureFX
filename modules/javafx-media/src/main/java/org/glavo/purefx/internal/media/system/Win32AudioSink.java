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
import java.util.Optional;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.media.system.MediaSystemABI.*;

/// Windows audio output sink supporting WASAPI (Vista+) with {@code winmm.dll} {@code waveOut} fallback.
@SuppressWarnings("restricted")
public final class Win32AudioSink {
    private static final int COINIT_MULTITHREADED = 0;
    private static final int CLSCTX_ALL = 23;
    private static final int AUDCLNT_SHAREMODE_SHARED = 0;
    private static final int AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM = 0x80000000;
    private static final int AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY = 0x08000000;
    private static final short WAVE_FORMAT_PCM = 1;
    private static final short WAVE_FORMAT_IEEE_FLOAT = 3;

    private static final MemorySegment CLSID_MM_DEVICE_ENUMERATOR = guid("bcde0395-e52f-467c-8e3d-c4579291692e");
    private static final MemorySegment IID_IMM_DEVICE_ENUMERATOR = guid("a95664d2-9614-4f35-a746-de8db63617e6");
    private static final MemorySegment IID_IAUDIO_CLIENT = guid("1cb9ad4c-dbfa-4c32-b178-c2f568a703b2");
    private static final MemorySegment IID_IAUDIO_RENDER_CLIENT = guid("f294acfc-3146-4483-a7bf-addca7c260e2");

    private Win32AudioSink() {}

    public static Optional<PureAudioSink> openWasapi(int sampleRate, int channels) {
        if (!isWindows() || !isWindowsABISupported()) {
            return Optional.empty();
        }
        Optional<SymbolLookup> oleOpt = tryLoadLibrary("ole32.dll");
        if (oleOpt.isEmpty()) {
            return Optional.empty();
        }
        SymbolLookup ole32 = oleOpt.get();
        Optional<MemorySegment> coInitFn = ole32.find("CoInitializeEx");
        Optional<MemorySegment> coCreateFn = ole32.find("CoCreateInstance");
        Optional<MemorySegment> coUninitFn = ole32.find("CoUninitialize");
        if (coInitFn.isEmpty() || coCreateFn.isEmpty() || coUninitFn.isEmpty()) {
            return Optional.empty();
        }
        try (Arena initArena = Arena.ofConfined()) {
            int hrInit = (int) callStdcall("ipi", coInitFn.get(), NULL, COINIT_MULTITHREADED);
            boolean needUninit = (hrInit == 0 || hrInit == 1); // S_OK or S_FALSE
            MemorySegment enumerator = NULL;
            MemorySegment device = NULL;
            MemorySegment client = NULL;
            MemorySegment renderClient = NULL;
            try {
                MemorySegment outPtr = initArena.allocate(ADDRESS);
                int hr = (int) callStdcall("ippipp", coCreateFn.get(),
                        CLSID_MM_DEVICE_ENUMERATOR, NULL, CLSCTX_ALL, IID_IMM_DEVICE_ENUMERATOR, outPtr);
                if (hr < 0)
                    return Optional.empty();
                enumerator = outPtr.get(ADDRESS, 0);

                // IMMDeviceEnumerator::GetDefaultAudioEndpoint (vtable index 4)
                outPtr.set(ADDRESS, 0, NULL);
                hr = (int) callStdcall("ipiip", comVtable(enumerator, 4), enumerator, 0, 0, outPtr);
                if (hr < 0)
                    return Optional.empty();
                device = outPtr.get(ADDRESS, 0);

                // IMMDevice::Activate (vtable index 3)
                outPtr.set(ADDRESS, 0, NULL);
                hr = (int) callStdcall("ippipp", comVtable(device, 3), device, IID_IAUDIO_CLIENT, CLSCTX_ALL, NULL,
                        outPtr);
                if (hr < 0)
                    return Optional.empty();
                client = outPtr.get(ADDRESS, 0);

                // WAVEFORMATEX for IEEE Float32 PCM
                MemorySegment wfx = initArena.allocate(18, 2);
                int bytesPerSample = 4;
                int blockAlign = channels * bytesPerSample;
                wfx.set(JAVA_SHORT, 0, WAVE_FORMAT_IEEE_FLOAT);
                wfx.set(JAVA_SHORT, 2, (short) channels);
                wfx.set(JAVA_INT, 4, sampleRate);
                wfx.set(JAVA_INT, 8, sampleRate * blockAlign);
                wfx.set(JAVA_SHORT, 12, (short) blockAlign);
                wfx.set(JAVA_SHORT, 14, (short) 32);
                wfx.set(JAVA_SHORT, 16, (short) 0);

                // IAudioClient::Initialize (vtable index 3): 100ms buffer = 1_000_000 * 100ns units
                int flags = AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM | AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
                hr = (int) callStdcall("ipiillpp", comVtable(client, 3), client,
                        AUDCLNT_SHAREMODE_SHARED, flags, 1_000_000L, 0L, wfx, NULL);
                if (hr < 0)
                    return Optional.empty();

                MemorySegment bufFramesPtr = initArena.allocate(JAVA_INT);
                // IAudioClient::GetBufferSize (vtable index 4)
                hr = (int) callStdcall("ipp", comVtable(client, 4), client, bufFramesPtr);
                if (hr < 0)
                    return Optional.empty();
                int bufferFrames = bufFramesPtr.get(JAVA_INT, 0);

                // IAudioClient::GetService (vtable index 14)
                outPtr.set(ADDRESS, 0, NULL);
                hr = (int) callStdcall("ippp", comVtable(client, 14), client, IID_IAUDIO_RENDER_CLIENT, outPtr);
                if (hr < 0)
                    return Optional.empty();
                renderClient = outPtr.get(ADDRESS, 0);

                // IAudioClient::Start (vtable index 10)
                hr = (int) callStdcall("ip", comVtable(client, 10), client);
                if (hr < 0)
                    return Optional.empty();

                WasapiSink sink = new WasapiSink(enumerator, device, client, renderClient,
                        sampleRate, channels, bufferFrames, needUninit ? coUninitFn.get() : NULL);
                enumerator = device = client = renderClient = NULL;
                needUninit = false;
                return Optional.of(sink);
            } finally {
                releaseCom(renderClient);
                releaseCom(client);
                releaseCom(device);
                releaseCom(enumerator);
                if (needUninit)
                    callStdcall("v", coUninitFn.get());
            }
        } catch (RuntimeException | LinkageError unavailable) {
            return Optional.empty();
        }
    }

    private static void releaseCom(MemorySegment obj) {
        if (obj != null && obj.address() != 0) {
            callStdcall("ip", comVtable(obj, 2), obj);
        }
    }

    private static final class WasapiSink implements PureAudioSink {
        private final MemorySegment enumerator;
        private final MemorySegment device;
        private final MemorySegment client;
        private final MemorySegment renderClient;
        private final MemorySegment coUninitFn;
        private final int sampleRate;
        private final int channels;
        private final int bufferFrames;
        private final Arena scratchArena = Arena.ofShared();
        private final MemorySegment tempPtr;
        private final MemorySegment tempInt;
        private volatile boolean closed;
        private volatile int lastPadding;

        WasapiSink(MemorySegment enumerator, MemorySegment device, MemorySegment client,
                MemorySegment renderClient, int sampleRate, int channels, int bufferFrames,
                MemorySegment coUninitFn) {
            this.enumerator = enumerator;
            this.device = device;
            this.client = client;
            this.renderClient = renderClient;
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.bufferFrames = Math.max(1, bufferFrames);
            this.coUninitFn = coUninitFn;
            this.tempPtr = scratchArena.allocate(ADDRESS);
            this.tempInt = scratchArena.allocate(JAVA_INT);
        }

        @Override
        public synchronized void write(float[] interleaved, int offset, int frameCount) {
            int remaining = frameCount;
            int srcFrame = offset / channels;
            while (!closed && remaining > 0) {
                int hr = (int) callStdcall("ipp", comVtable(client, 6), client, tempInt); // GetCurrentPadding
                if (hr < 0)
                    return;
                int padding = tempInt.get(JAVA_INT, 0);
                lastPadding = padding;
                int available = bufferFrames - padding;
                if (available <= 0) {
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    continue;
                }
                int chunk = Math.min(remaining, available);
                tempPtr.set(ADDRESS, 0, NULL);
                hr = (int) callStdcall("ipip", comVtable(renderClient, 3), renderClient, chunk, tempPtr); // GetBuffer
                if (hr < 0)
                    return;
                MemorySegment dst = tempPtr.get(ADDRESS, 0).reinterpret((long) chunk * channels * 4L);
                MemorySegment.copy(interleaved, srcFrame * channels, dst, JAVA_FLOAT, 0, chunk * channels);
                callStdcall("ipii", comVtable(renderClient, 4), renderClient, chunk, 0); // ReleaseBuffer
                srcFrame += chunk;
                remaining -= chunk;
            }
        }

        @Override
        public double latencySeconds() {
            return lastPadding / (double) sampleRate;
        }

        @Override
        public void pause() {
            if (!closed)
                callStdcall("ip", comVtable(client, 11), client);
        } // Stop

        @Override
        public void resume() {
            if (!closed)
                callStdcall("ip", comVtable(client, 10), client);
        } // Start

        @Override
        public void flush() {
            if (!closed) {
                callStdcall("ip", comVtable(client, 11), client); // Stop
                callStdcall("ip", comVtable(client, 12), client); // Reset
                lastPadding = 0;
            }
        }

        @Override
        public synchronized void close() {
            if (closed)
                return;
            closed = true;
            callStdcall("ip", comVtable(client, 11), client); // Stop
            releaseCom(renderClient);
            releaseCom(client);
            releaseCom(device);
            releaseCom(enumerator);
            scratchArena.close();
            if (coUninitFn.address() != 0) {
                callStdcall("v", coUninitFn);
            }
        }
    }

    /// Fallback S16LE {@code winmm.dll} {@code waveOut} sink (works on Windows XP and 32-bit Encore JDK).
    public static Optional<PureAudioSink> openWaveOut(int sampleRate, int channels) {
        if (!isWindows() || !isWindowsABISupported()) {
            return Optional.empty();
        }
        Optional<SymbolLookup> winmmOpt = tryLoadLibrary("winmm.dll");
        if (winmmOpt.isEmpty()) {
            return Optional.empty();
        }
        SymbolLookup winmm = winmmOpt.get();
        Optional<MemorySegment> openFn = winmm.find("waveOutOpen");
        Optional<MemorySegment> prepFn = winmm.find("waveOutPrepareHeader");
        Optional<MemorySegment> writeFn = winmm.find("waveOutWrite");
        Optional<MemorySegment> pauseFn = winmm.find("waveOutPause");
        Optional<MemorySegment> restartFn = winmm.find("waveOutRestart");
        Optional<MemorySegment> resetFn = winmm.find("waveOutReset");
        Optional<MemorySegment> unprepFn = winmm.find("waveOutUnprepareHeader");
        Optional<MemorySegment> closeFn = winmm.find("waveOutClose");
        if (openFn.isEmpty() || prepFn.isEmpty() || writeFn.isEmpty() || resetFn.isEmpty()
                || unprepFn.isEmpty() || closeFn.isEmpty()) {
            return Optional.empty();
        }
        Arena arena = Arena.ofShared();
        try {
            MemorySegment hWaveOutPtr = arena.allocate(ADDRESS);
            MemorySegment wfx = arena.allocate(18, 2);
            int blockAlign = channels * 2;
            wfx.set(JAVA_SHORT, 0, WAVE_FORMAT_PCM);
            wfx.set(JAVA_SHORT, 2, (short) channels);
            wfx.set(JAVA_INT, 4, sampleRate);
            wfx.set(JAVA_INT, 8, sampleRate * blockAlign);
            wfx.set(JAVA_SHORT, 12, (short) blockAlign);
            wfx.set(JAVA_SHORT, 14, (short) 16);
            wfx.set(JAVA_SHORT, 16, (short) 0);

            int mmr = (int) callStdcall("ipipppi", openFn.get(), hWaveOutPtr, -1, wfx, NULL, NULL, 0);
            if (mmr != 0) {
                arena.close();
                return Optional.empty();
            }
            MemorySegment hWaveOut = hWaveOutPtr.get(ADDRESS, 0);
            return Optional.of(new WaveOutSink(arena, hWaveOut, prepFn.get(), writeFn.get(),
                    pauseFn.orElse(NULL), restartFn.orElse(NULL), resetFn.get(), unprepFn.get(), closeFn.get(),
                    sampleRate, channels));
        } catch (RuntimeException | LinkageError unavailable) {
            arena.close();
            return Optional.empty();
        }
    }

    private static final class WaveOutSink implements PureAudioSink {
        private static final int BUFFER_COUNT = 4;
        private static final int BUFFER_FRAMES = 2048;
        private static final int WHDR_DONE = 0x00000001;
        private static final int WHDR_PREPARED = 0x00000002;

        // WAVEHDR layout differs between 32-bit and 64-bit Windows due to pointer alignment.
        private static final long PTR_SIZE = ADDRESS.byteSize();
        private static final long OFF_LEN = PTR_SIZE;
        private static final long OFF_FLAGS = PTR_SIZE + 8;
        private static final long HDR_SIZE = PTR_SIZE == 8 ? 48 : 32;

        private final Arena arena;
        private final MemorySegment hWaveOut;
        private final MemorySegment prepFn, writeFn, pauseFn, restartFn, resetFn, unprepFn, closeFn;
        private final int sampleRate;
        private final int channels;
        private final MemorySegment[] headers = new MemorySegment[BUFFER_COUNT];
        private final MemorySegment[] buffers = new MemorySegment[BUFFER_COUNT];
        private final boolean[] inFlight = new boolean[BUFFER_COUNT];
        private int nextIndex;
        private volatile boolean closed;

        WaveOutSink(Arena arena, MemorySegment hWaveOut, MemorySegment prepFn, MemorySegment writeFn,
                MemorySegment pauseFn, MemorySegment restartFn, MemorySegment resetFn,
                MemorySegment unprepFn, MemorySegment closeFn, int sampleRate, int channels) {
            this.arena = arena;
            this.hWaveOut = hWaveOut;
            this.prepFn = prepFn;
            this.writeFn = writeFn;
            this.pauseFn = pauseFn;
            this.restartFn = restartFn;
            this.resetFn = resetFn;
            this.unprepFn = unprepFn;
            this.closeFn = closeFn;
            this.sampleRate = sampleRate;
            this.channels = channels;
            int byteSize = BUFFER_FRAMES * channels * 2;
            for (int i = 0; i < BUFFER_COUNT; i++) {
                headers[i] = arena.allocate(HDR_SIZE, 8);
                buffers[i] = arena.allocate(byteSize, 2);
                headers[i].set(ADDRESS, 0, buffers[i]);
                headers[i].set(JAVA_INT, OFF_LEN, byteSize);
                headers[i].set(JAVA_INT, OFF_FLAGS, 0);
            }
        }

        @Override
        public synchronized void write(float[] interleaved, int offset, int frameCount) {
            int remaining = frameCount;
            int srcFrame = offset / channels;
            while (!closed && remaining > 0) {
                MemorySegment hdr = headers[nextIndex];
                if (inFlight[nextIndex]) {
                    while (!closed && (hdr.get(JAVA_INT, OFF_FLAGS) & WHDR_DONE) == 0) {
                        try {
                            Thread.sleep(2);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    if (closed)
                        return;
                    callStdcall("ippi", unprepFn, hWaveOut, hdr, (int) HDR_SIZE);
                    inFlight[nextIndex] = false;
                }
                int chunk = Math.min(remaining, BUFFER_FRAMES);
                int bytes = chunk * channels * 2;
                MemorySegment buf = buffers[nextIndex];
                for (int i = 0; i < chunk * channels; i++) {
                    float s = Math.clamp(interleaved[srcFrame * channels + i], -1.0f, 1.0f);
                    buf.set(JAVA_SHORT, i * 2L, (short) Math.round(s * 32767.0f));
                }
                hdr.set(JAVA_INT, OFF_LEN, bytes);
                hdr.set(JAVA_INT, OFF_FLAGS, 0);
                if ((int) callStdcall("ippi", prepFn, hWaveOut, hdr, (int) HDR_SIZE) == 0) {
                    if ((int) callStdcall("ippi", writeFn, hWaveOut, hdr, (int) HDR_SIZE) == 0) {
                        inFlight[nextIndex] = true;
                        nextIndex = (nextIndex + 1) % BUFFER_COUNT;
                    }
                }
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
            if (!closed && pauseFn.address() != 0)
                callStdcall("ip", pauseFn, hWaveOut);
        }

        @Override
        public void resume() {
            if (!closed && restartFn.address() != 0)
                callStdcall("ip", restartFn, hWaveOut);
        }

        @Override
        public void flush() {
            if (!closed) {
                callStdcall("ip", resetFn, hWaveOut);
                for (int i = 0; i < BUFFER_COUNT; i++) {
                    if (inFlight[i]) {
                        callStdcall("ippi", unprepFn, hWaveOut, headers[i], (int) HDR_SIZE);
                        inFlight[i] = false;
                    }
                }
            }
        }

        @Override
        public synchronized void close() {
            if (closed)
                return;
            closed = true;
            callStdcall("ip", resetFn, hWaveOut);
            for (int i = 0; i < BUFFER_COUNT; i++) {
                if ((headers[i].get(JAVA_INT, OFF_FLAGS) & WHDR_PREPARED) != 0 || inFlight[i]) {
                    callStdcall("ippi", unprepFn, hWaveOut, headers[i], (int) HDR_SIZE);
                }
            }
            callStdcall("ip", closeFn, hWaveOut);
            arena.close();
        }
    }
}
