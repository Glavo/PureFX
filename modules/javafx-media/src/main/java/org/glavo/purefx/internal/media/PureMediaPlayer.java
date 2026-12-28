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

import com.sun.media.jfxmedia.Media;
import com.sun.media.jfxmedia.MediaError;
import com.sun.media.jfxmedia.MediaException;
import com.sun.media.jfxmedia.MediaPlayer;
import com.sun.media.jfxmedia.control.MediaPlayerOverlay;
import com.sun.media.jfxmedia.control.VideoRenderControl;
import com.sun.media.jfxmedia.effects.AudioEqualizer;
import com.sun.media.jfxmedia.effects.AudioSpectrum;
import com.sun.media.jfxmedia.events.AudioSpectrumEvent;
import com.sun.media.jfxmedia.events.AudioSpectrumListener;
import com.sun.media.jfxmedia.events.BufferListener;
import com.sun.media.jfxmedia.events.BufferProgressEvent;
import com.sun.media.jfxmedia.events.MarkerEvent;
import com.sun.media.jfxmedia.events.MarkerListener;
import com.sun.media.jfxmedia.events.MediaErrorListener;
import com.sun.media.jfxmedia.events.NewFrameEvent;
import com.sun.media.jfxmedia.events.PlayerStateEvent;
import com.sun.media.jfxmedia.events.PlayerStateEvent.PlayerState;
import com.sun.media.jfxmedia.events.PlayerStateListener;
import com.sun.media.jfxmedia.events.PlayerTimeListener;
import com.sun.media.jfxmedia.events.VideoFrameRateListener;
import com.sun.media.jfxmedia.events.VideoRendererListener;
import com.sun.media.jfxmedia.events.VideoTrackSizeListener;
import com.sun.media.jfxmedia.track.Track;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.purefx.internal.media.dsp.LinearResampler;
import org.glavo.purefx.internal.media.dsp.MasterClock;
import org.glavo.purefx.internal.media.dsp.PureAudioEqualizer;
import org.glavo.purefx.internal.media.dsp.PureAudioSpectrum;
import org.glavo.purefx.internal.media.system.PureAudioSink;

/// Unified PureFX media player with pure-Java DSP, A/V synchronization, and full state machine.
public final class PureMediaPlayer implements MediaPlayer, VideoRenderControl {
    private static final int OUTPUT_SAMPLE_RATE = 48000;
    private static final int OUTPUT_CHANNELS = 2;

    private final PureMediaRuntime runtime;
    private final PureMedia media;
    private final PureMediaSource source;
    private final PureMediaBackend backend;

    private final PureAudioEqualizer equalizer = new PureAudioEqualizer();
    private final PureAudioSpectrum spectrum = new PureAudioSpectrum();
    private final MasterClock clock = new MasterClock();

    private final List<WeakReference<MediaErrorListener>> errorListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<PlayerStateListener>> stateListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<PlayerTimeListener>> timeListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<VideoTrackSizeListener>> sizeListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<MarkerListener>> markerListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<BufferListener>> bufferListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<AudioSpectrumListener>> spectrumListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<VideoRendererListener>> videoListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<VideoFrameRateListener>> fpsListeners = new CopyOnWriteArrayList<>();

    private final List<PlayerStateEvent> cachedStateEvents = new ArrayList<>();
    private final List<Double> cachedTimeEvents = new ArrayList<>();
    private final List<BufferProgressEvent> cachedBufferEvents = new ArrayList<>();
    private final List<CachedError> cachedErrorEvents = new ArrayList<>();
    private final Object cacheLock = new Object();

    private final Object controlLock = new Object();
    private final Set<String> firedMarkers = ConcurrentHashMap.newKeySet();

    private volatile PlayerState state = PlayerState.UNKNOWN;
    private volatile boolean disposed;
    private volatile double durationSeconds = -1.0;
    private volatile double startTime = 0.0;
    private volatile double stopTime = Double.POSITIVE_INFINITY;
    private volatile float rate = 1.0f;
    private volatile float volume = 1.0f;
    private volatile float balance = 0.0f;
    private volatile boolean mute;
    private volatile long audioSyncDelayMillis;
    private volatile int frameWidth;
    private volatile int frameHeight;

    private PureMediaDecoder decoder;
    private PureAudioSink audioSink;
    private Thread videoThread;
    private Thread audioThread;
    private final AtomicInteger seekGeneration = new AtomicInteger();
    private final AtomicBoolean audioEos = new AtomicBoolean();
    private final AtomicBoolean videoEos = new AtomicBoolean();
    private final AtomicBoolean eosEmitted = new AtomicBoolean();
    private volatile boolean playActive;
    private volatile boolean pauseRequested;

    private final Object firstFrameLock = new Object();
    private NewFrameEvent cachedFirstFrame;

    private record CachedError(Object source, int code, String message) {}

    public PureMediaPlayer(PureMediaRuntime runtime, PureMedia media, PureMediaSource source,
            PureMediaBackend backend) {
        this.runtime = runtime;
        this.media = media;
        this.source = source;
        this.backend = backend;
        initDecoder();
    }

    private void initDecoder() {
        try {
            PureMediaDecoder opened = backend.openDecoder(source);
            synchronized (controlLock) {
                if (disposed) {
                    opened.close();
                    return;
                }
                this.decoder = opened;
                this.durationSeconds = opened.durationSeconds();
                this.frameWidth = opened.videoWidth();
                this.frameHeight = opened.videoHeight();
                for (Track track : opened.tracks()) {
                    media.addTrackInternal(track);
                }
            }
            if (durationSeconds >= 0.0) {
                emitDuration(durationSeconds);
                emitBufferProgress(new BufferProgressEvent(durationSeconds, 0, 1, 1));
            }
            if (frameWidth > 0 && frameHeight > 0) {
                emitVideoSize(frameWidth, frameHeight);
            }
            if (opened.hasVideo()) {
                PureVideoBuffer first = opened.nextVideoFrame();
                if (first != null) {
                    publishFrame(first, true);
                }
            }
            clock.seek(startTime);
            emitState(PlayerState.READY, startTime, null);
        } catch (Throwable failure) {
            int code = failure instanceof MediaException me && me.getMediaError() != null
                    ? me.getMediaError().code()
                    : MediaError.ERROR_MEDIA_CORRUPTED.code();
            emitError(this, code, failure.getMessage() == null ? failure.toString() : failure.getMessage());
            emitState(PlayerState.HALTED, 0.0, failure.getMessage());
        }
    }

    @Override
    public void play() {
        synchronized (controlLock) {
            if (disposed || decoder == null || state == PlayerState.HALTED) {
                return;
            }
            if (state == PlayerState.PLAYING && playActive) {
                if (rate > 0.0f) {
                    clock.resume();
                }
                return;
            }
            if (state == PlayerState.FINISHED || state == PlayerState.STOPPED) {
                safeSeekDecoder(startTime);
                clock.seek(startTime);
                firedMarkers.clear();
                eosEmitted.set(false);
                audioEos.set(!decoder.hasAudio());
                videoEos.set(!decoder.hasVideo());
                equalizer.reset();
                spectrum.reset();
            } else if (state == PlayerState.READY) {
                audioEos.set(!decoder.hasAudio());
                videoEos.set(!decoder.hasVideo());
                eosEmitted.set(false);
            }
            pauseRequested = false;
            playActive = true;
            clock.start(clock.currentTimeSeconds(), rate);
            ensureWorkers();
            controlLock.notifyAll();
        }
        emitState(PlayerState.PLAYING, clock.currentTimeSeconds(), null);
    }

    @Override
    public void pause() {
        synchronized (controlLock) {
            if (disposed || decoder == null || state == PlayerState.HALTED) {
                return;
            }
            pauseRequested = true;
            clock.pause();
            if (audioSink != null) {
                audioSink.pause();
            }
            controlLock.notifyAll();
        }
        emitState(PlayerState.PAUSED, clock.currentTimeSeconds(), null);
    }

    @Override
    public void stop() {
        synchronized (controlLock) {
            if (disposed || decoder == null || state == PlayerState.HALTED) {
                return;
            }
            playActive = false;
            pauseRequested = false;
            clock.pause();
            if (audioSink != null) {
                audioSink.flush();
            }
            safeSeekDecoder(startTime);
            clock.seek(startTime);
            firedMarkers.clear();
            equalizer.reset();
            spectrum.reset();
            eosEmitted.set(false);
            seekGeneration.incrementAndGet();
            controlLock.notifyAll();
        }
        emitState(PlayerState.STOPPED, startTime, null);
    }

    @Override
    public void seek(double streamTime) {
        boolean resumeFromFinish;
        double target;
        synchronized (controlLock) {
            if (disposed || decoder == null || state == PlayerState.STOPPED || state == PlayerState.HALTED) {
                return;
            }
            target = Math.max(0.0, streamTime);
            if (durationSeconds >= 0.0 && Double.isFinite(durationSeconds)) {
                target = Math.min(target, durationSeconds);
            }
            resumeFromFinish = (state == PlayerState.FINISHED);
            if (audioSink != null) {
                audioSink.flush();
            }
            safeSeekDecoder(target);
            clock.seek(target);
            firedMarkers.clear();
            equalizer.reset();
            spectrum.reset();
            audioEos.set(!decoder.hasAudio());
            videoEos.set(!decoder.hasVideo());
            eosEmitted.set(false);
            seekGeneration.incrementAndGet();

            if (!resumeFromFinish && decoder.hasVideo()
                    && (state == PlayerState.PAUSED || state == PlayerState.READY)) {
                try {
                    PureVideoBuffer preroll = decoder.nextVideoFrame();
                    if (preroll != null) {
                        publishFrame(preroll, false);
                    }
                } catch (IOException ignored) {
                }
            }
            if (resumeFromFinish) {
                pauseRequested = false;
                playActive = true;
                clock.start(target, rate);
                ensureWorkers();
            }
            controlLock.notifyAll();
        }
        if (resumeFromFinish) {
            emitState(PlayerState.PLAYING, target, null);
        }
    }

    private void safeSeekDecoder(double target) {
        try {
            decoder.seek(target);
        } catch (IOException e) {
            emitError(this, MediaError.ERROR_MEDIA_CORRUPTED.code(), e.getMessage());
        }
    }

    private void ensureWorkers() {
        if (decoder.hasAudio() && (audioThread == null || !audioThread.isAlive())) {
            audioThread = Thread.ofPlatform().daemon(true).name("PureFX-Media-Audio").start(this::audioLoop);
        }
        if (decoder.hasVideo() && (videoThread == null || !videoThread.isAlive())) {
            videoThread = Thread.ofPlatform().daemon(true).name("PureFX-Media-Video").start(this::videoLoop);
        }
    }

    private void audioLoop() {
        try {
            PureAudioSink sink = openAudioSinkIfNeeded();
            boolean hardwareClock = sink != null && !sink.isNullSink();
            clock.setAudioDriven(hardwareClock);
            int localGen = seekGeneration.get();

            while (!disposed && !Thread.currentThread().isInterrupted()) {
                synchronized (controlLock) {
                    while (!disposed && (!playActive || pauseRequested || rate <= 0.0f || audioEos.get())) {
                        if (audioSink != null && pauseRequested) {
                            audioSink.pause();
                        }
                        try {
                            controlLock.wait(50);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    if (disposed) {
                        return;
                    }
                    localGen = seekGeneration.get();
                }

                PureMediaDecoder.AudioChunk chunk = decoder.nextAudioPcm();
                if (localGen != seekGeneration.get()) {
                    continue;
                }
                if (chunk == null) {
                    audioEos.set(true);
                    checkFinish();
                    continue;
                }
                double chunkPts = chunk.ptsSeconds() + (audioSyncDelayMillis / 1000.0);
                if (chunkPts > stopTime) {
                    audioEos.set(true);
                    checkFinish();
                    continue;
                }

                float[] processed = LinearResampler.processStereo(
                        chunk.samples(), chunk.frameCount(), chunk.channels(), chunk.sampleRate(),
                        OUTPUT_SAMPLE_RATE, rate, volume, balance, mute);
                int outFrames = processed.length / OUTPUT_CHANNELS;
                if (outFrames > 0) {
                    equalizer.process(processed, outFrames, OUTPUT_CHANNELS, OUTPUT_SAMPLE_RATE);
                    if (spectrum.process(processed, outFrames, OUTPUT_CHANNELS, OUTPUT_SAMPLE_RATE, chunkPts)) {
                        double dur = (double) outFrames / OUTPUT_SAMPLE_RATE;
                        emitSpectrum(new AudioSpectrumEvent(spectrum, chunkPts, dur, false));
                    }
                    if (sink != null && localGen == seekGeneration.get()) {
                        sink.resume();
                        sink.write(processed, 0, outFrames);
                        if (hardwareClock && localGen == seekGeneration.get()) {
                            double endPts = chunkPts + (chunk.frameCount() / (double) chunk.sampleRate());
                            clock.updateAudioPts(endPts, sink.latencySeconds());
                        }
                    }
                }
                checkMarkers(clock.currentTimeSeconds());
            }
        } catch (Throwable failure) {
            if (!disposed) {
                emitError(this, MediaError.ERROR_MEDIA_CORRUPTED.code(),
                        failure.getMessage() == null ? failure.toString() : failure.getMessage());
            }
        } finally {
            clock.setAudioDriven(false);
        }
    }

    private PureAudioSink openAudioSinkIfNeeded() {
        synchronized (controlLock) {
            if (audioSink == null && !disposed) {
                audioSink = PureAudioSink.open(OUTPUT_SAMPLE_RATE, OUTPUT_CHANNELS);
            }
            return audioSink;
        }
    }

    private void videoLoop() {
        long lastFrameNanos = 0L;
        int localGen = seekGeneration.get();
        while (!disposed && !Thread.currentThread().isInterrupted()) {
            synchronized (controlLock) {
                while (!disposed && (!playActive || pauseRequested || rate <= 0.0f || videoEos.get())) {
                    try {
                        controlLock.wait(50);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (disposed) {
                    return;
                }
                localGen = seekGeneration.get();
            }

            PureVideoBuffer frame;
            try {
                frame = decoder.nextVideoFrame();
            } catch (IOException e) {
                if (!disposed) {
                    emitError(this, MediaError.ERROR_MEDIA_CORRUPTED.code(), e.getMessage());
                }
                videoEos.set(true);
                checkFinish();
                continue;
            }
            if (localGen != seekGeneration.get()) {
                if (frame != null) {
                    frame.releaseFrame();
                }
                continue;
            }
            if (frame == null) {
                videoEos.set(true);
                checkFinish();
                continue;
            }

            double pts = frame.getTimestamp();
            if (pts > stopTime) {
                frame.releaseFrame();
                videoEos.set(true);
                checkFinish();
                continue;
            }

            while (!disposed && playActive && !pauseRequested && localGen == seekGeneration.get()) {
                double now = clock.currentTimeSeconds();
                double delta = (pts - now) / Math.max(0.001, rate);
                if (delta <= 0.005) {
                    break;
                }
                long sleepMillis = Math.min(20L, Math.max(1L, (long) (delta * 1000.0)));
                synchronized (controlLock) {
                    try {
                        controlLock.wait(sleepMillis);
                    } catch (InterruptedException e) {
                        frame.releaseFrame();
                        return;
                    }
                }
            }
            if (disposed || localGen != seekGeneration.get()) {
                frame.releaseFrame();
                continue;
            }

            double behind = clock.currentTimeSeconds() - pts;
            if (behind > 0.08 && !videoEos.get()) {
                frame.releaseFrame();
                continue;
            }

            publishFrame(frame, false);
            checkMarkers(pts);

            long nowNanos = System.nanoTime();
            if (lastFrameNanos > 0L && !fpsListeners.isEmpty()) {
                double measured = 1_000_000_000.0 / Math.max(1L, nowNanos - lastFrameNanos);
                for (WeakReference<VideoFrameRateListener> ref : fpsListeners) {
                    VideoFrameRateListener l = ref.get();
                    if (l != null) {
                        l.onFrameRateChanged(measured);
                    } else {
                        fpsListeners.remove(ref);
                    }
                }
            }
            lastFrameNanos = nowNanos;
        }
    }

    private void checkFinish() {
        if (audioEos.get() && videoEos.get() && eosEmitted.compareAndSet(false, true)) {
            double endTime = durationSeconds >= 0.0 ? Math.min(durationSeconds, stopTime) : clock.currentTimeSeconds();
            checkMarkers(endTime);
            playActive = false;
            clock.pause();
            emitState(PlayerState.FINISHED, Math.max(0.0, endTime), null);
        }
    }

    private void checkMarkers(double nowSeconds) {
        Map<String, Double> markers = media.snapshotMarkers();
        if (markers.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Double> entry : markers.entrySet()) {
            double markerTime = entry.getValue();
            if (nowSeconds >= markerTime && firedMarkers.add(entry.getKey())) {
                MarkerEvent evt = new MarkerEvent(entry.getKey(), markerTime);
                for (WeakReference<MarkerListener> ref : markerListeners) {
                    MarkerListener listener = ref.get();
                    if (listener != null) {
                        listener.onMarker(evt);
                    } else {
                        markerListeners.remove(ref);
                    }
                }
            }
        }
    }

    private void publishFrame(PureVideoBuffer frame, boolean isFirst) {
        NewFrameEvent event = new NewFrameEvent(frame);
        if (isFirst) {
            synchronized (firstFrameLock) {
                if (cachedFirstFrame != null) {
                    cachedFirstFrame.getFrameData().releaseFrame();
                }
                frame.holdFrame();
                cachedFirstFrame = event;
            }
        }
        boolean delivered = false;
        for (WeakReference<VideoRendererListener> ref : videoListeners) {
            VideoRendererListener listener = ref.get();
            if (listener != null) {
                listener.videoFrameUpdated(event);
                delivered = true;
            } else {
                videoListeners.remove(ref);
            }
        }
        frame.releaseFrame();
    }

    private void emitState(PlayerState newState, double time, String message) {
        this.state = newState;
        PlayerStateEvent event = new PlayerStateEvent(newState, Math.max(0.0, time), message);
        synchronized (cacheLock) {
            if (stateListeners.isEmpty()) {
                cachedStateEvents.add(event);
                return;
            }
        }
        dispatchState(event);
    }

    private void dispatchState(PlayerStateEvent event) {
        for (WeakReference<PlayerStateListener> ref : stateListeners) {
            PlayerStateListener listener = ref.get();
            if (listener == null) {
                stateListeners.remove(ref);
                continue;
            }
            switch (event.getState()) {
                case READY -> listener.onReady(event);
                case PLAYING -> listener.onPlaying(event);
                case PAUSED -> listener.onPause(event);
                case STOPPED -> listener.onStop(event);
                case STALLED -> listener.onStall(event);
                case FINISHED -> listener.onFinish(event);
                case HALTED -> listener.onHalt(event);
                default -> {
                }
            }
        }
    }

    private void emitDuration(double duration) {
        synchronized (cacheLock) {
            if (timeListeners.isEmpty()) {
                cachedTimeEvents.add(duration);
                return;
            }
        }
        for (WeakReference<PlayerTimeListener> ref : timeListeners) {
            PlayerTimeListener listener = ref.get();
            if (listener != null) {
                listener.onDurationChanged(duration);
            } else {
                timeListeners.remove(ref);
            }
        }
    }

    private void emitBufferProgress(BufferProgressEvent evt) {
        synchronized (cacheLock) {
            if (bufferListeners.isEmpty()) {
                cachedBufferEvents.add(evt);
                return;
            }
        }
        for (WeakReference<BufferListener> ref : bufferListeners) {
            BufferListener listener = ref.get();
            if (listener != null) {
                listener.onBufferProgress(evt);
            } else {
                bufferListeners.remove(ref);
            }
        }
    }

    private void emitVideoSize(int width, int height) {
        for (WeakReference<VideoTrackSizeListener> ref : sizeListeners) {
            VideoTrackSizeListener listener = ref.get();
            if (listener != null) {
                listener.onSizeChanged(width, height);
            } else {
                sizeListeners.remove(ref);
            }
        }
    }

    private void emitError(Object src, int code, String message) {
        synchronized (cacheLock) {
            if (errorListeners.isEmpty()) {
                cachedErrorEvents.add(new CachedError(src, code, message));
                return;
            }
        }
        for (WeakReference<MediaErrorListener> ref : errorListeners) {
            MediaErrorListener listener = ref.get();
            if (listener != null) {
                listener.onError(src, code, message);
            } else {
                errorListeners.remove(ref);
            }
        }
    }

    private void emitSpectrum(AudioSpectrumEvent evt) {
        for (WeakReference<AudioSpectrumListener> ref : spectrumListeners) {
            AudioSpectrumListener listener = ref.get();
            if (listener != null) {
                listener.onAudioSpectrumEvent(evt);
            } else {
                spectrumListeners.remove(ref);
            }
        }
    }

    @Override
    public void addMediaErrorListener(MediaErrorListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        List<CachedError> replay;
        synchronized (cacheLock) {
            errorListeners.add(new WeakReference<>(listener));
            replay = List.copyOf(cachedErrorEvents);
            cachedErrorEvents.clear();
        }
        for (CachedError e : replay)
            listener.onError(e.source(), e.code(), e.message());
    }

    @Override
    public void removeMediaErrorListener(MediaErrorListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        errorListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addMediaPlayerListener(PlayerStateListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        List<PlayerStateEvent> replay;
        synchronized (cacheLock) {
            stateListeners.add(new WeakReference<>(listener));
            replay = List.copyOf(cachedStateEvents);
            cachedStateEvents.clear();
        }
        for (PlayerStateEvent e : replay)
            dispatchState(e);
    }

    @Override
    public void removeMediaPlayerListener(PlayerStateListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        stateListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addMediaTimeListener(PlayerTimeListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        List<Double> replay;
        synchronized (cacheLock) {
            timeListeners.add(new WeakReference<>(listener));
            replay = List.copyOf(cachedTimeEvents);
            cachedTimeEvents.clear();
        }
        for (double d : replay)
            listener.onDurationChanged(d);
    }

    @Override
    public void removeMediaTimeListener(PlayerTimeListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        timeListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addVideoTrackSizeListener(VideoTrackSizeListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        sizeListeners.add(new WeakReference<>(listener));
        if (frameWidth > 0 && frameHeight > 0) {
            listener.onSizeChanged(frameWidth, frameHeight);
        }
    }

    @Override
    public void removeVideoTrackSizeListener(VideoTrackSizeListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        sizeListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addMarkerListener(MarkerListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        markerListeners.add(new WeakReference<>(listener));
    }

    @Override
    public void removeMarkerListener(MarkerListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        markerListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addBufferListener(BufferListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        List<BufferProgressEvent> replay;
        synchronized (cacheLock) {
            bufferListeners.add(new WeakReference<>(listener));
            replay = List.copyOf(cachedBufferEvents);
            cachedBufferEvents.clear();
        }
        for (BufferProgressEvent e : replay)
            listener.onBufferProgress(e);
    }

    @Override
    public void removeBufferListener(BufferListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        bufferListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addAudioSpectrumListener(AudioSpectrumListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        spectrumListeners.add(new WeakReference<>(listener));
    }

    @Override
    public void removeAudioSpectrumListener(AudioSpectrumListener listener) {
        if (listener == null)
            throw new IllegalArgumentException("listener == null");
        spectrumListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addVideoRendererListener(VideoRendererListener listener) {
        if (listener == null)
            return;
        synchronized (firstFrameLock) {
            if (cachedFirstFrame != null) {
                listener.videoFrameUpdated(cachedFirstFrame);
            }
        }
        videoListeners.add(new WeakReference<>(listener));
    }

    @Override
    public void removeVideoRendererListener(VideoRendererListener listener) {
        if (listener == null)
            return;
        videoListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public void addVideoFrameRateListener(VideoFrameRateListener listener) {
        if (listener != null)
            fpsListeners.add(new WeakReference<>(listener));
    }

    @Override
    public void removeVideoFrameRateListener(VideoFrameRateListener listener) {
        if (listener != null)
            fpsListeners.removeIf(r -> r.get() == null || r.get() == listener);
    }

    @Override
    public int getFrameWidth() {
        return frameWidth;
    }

    @Override
    public int getFrameHeight() {
        return frameHeight;
    }

    @Override
    public VideoRenderControl getVideoRenderControl() {
        return this;
    }

    @Override
    public MediaPlayerOverlay getMediaPlayerOverlay() {
        return null;
    }

    @Override
    public Media getMedia() {
        return media;
    }

    @Override
    public void setAudioSyncDelay(long delay) {
        this.audioSyncDelayMillis = delay;
    }

    @Override
    public long getAudioSyncDelay() {
        return audioSyncDelayMillis;
    }

    @Override
    public float getRate() {
        return rate;
    }

    @Override
    public void setRate(float rate) {
        float clamped = (float) Math.clamp(rate, 0.0, 8.0);
        this.rate = clamped;
        clock.setRate(clamped);
        synchronized (controlLock) {
            controlLock.notifyAll();
        }
    }

    @Override
    public double getPresentationTime() {
        return clock.currentTimeSeconds();
    }

    @Override
    public float getVolume() {
        return volume;
    }

    @Override
    public void setVolume(float volume) {
        this.volume = (float) Math.clamp(volume, 0.0, 1.0);
    }

    @Override
    public boolean getMute() {
        return mute;
    }

    @Override
    public void setMute(boolean enable) {
        this.mute = enable;
    }

    @Override
    public float getBalance() {
        return balance;
    }

    @Override
    public void setBalance(float balance) {
        this.balance = (float) Math.clamp(balance, -1.0, 1.0);
    }

    @Override
    public AudioEqualizer getEqualizer() {
        return equalizer;
    }

    @Override
    public AudioSpectrum getAudioSpectrum() {
        return spectrum;
    }

    @Override
    public double getDuration() {
        return durationSeconds;
    }

    @Override
    public double getStartTime() {
        return startTime;
    }

    @Override
    public void setStartTime(double streamTime) {
        this.startTime = Math.max(0.0, streamTime);
    }

    @Override
    public double getStopTime() {
        return stopTime;
    }

    @Override
    public void setStopTime(double streamTime) {
        this.stopTime = streamTime <= 0.0 ? Double.POSITIVE_INFINITY : streamTime;
    }

    @Override
    public PlayerState getState() {
        return state;
    }

    @Override
    public boolean isErrorEventCached() {
        synchronized (cacheLock) {
            return !cachedErrorEvents.isEmpty();
        }
    }

    @Override
    public void dispose() {
        Thread aThread;
        Thread vThread;
        PureAudioSink sink;
        PureMediaDecoder dec;
        synchronized (controlLock) {
            if (disposed) {
                return;
            }
            disposed = true;
            playActive = false;
            pauseRequested = false;
            clock.pause();
            aThread = audioThread;
            vThread = videoThread;
            sink = audioSink;
            dec = decoder;
            audioThread = null;
            videoThread = null;
            audioSink = null;
            decoder = null;
            controlLock.notifyAll();
        }
        if (aThread != null) {
            aThread.interrupt();
        }
        if (vThread != null) {
            vThread.interrupt();
        }
        if (sink != null) {
            sink.close();
        }
        joinQuietly(aThread);
        joinQuietly(vThread);
        if (dec != null) {
            dec.close();
        }
        synchronized (firstFrameLock) {
            if (cachedFirstFrame != null) {
                cachedFirstFrame.getFrameData().releaseFrame();
                cachedFirstFrame = null;
            }
        }
        for (WeakReference<VideoRendererListener> ref : videoListeners) {
            VideoRendererListener listener = ref.get();
            if (listener != null) {
                listener.releaseVideoFrames();
            }
        }
        runtime.unregisterPlayer(this);
    }

    private static void joinQuietly(Thread thread) {
        if (thread != null && thread != Thread.currentThread()) {
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
