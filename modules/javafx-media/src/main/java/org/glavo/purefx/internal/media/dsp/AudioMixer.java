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

package org.glavo.purefx.internal.media.dsp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;
import org.glavo.purefx.internal.media.system.PureAudioSink;

/// Polyphonic software mixer for low-latency {@code AudioClip} playback.
public final class AudioMixer {
    public static final int SAMPLE_RATE = 48000;
    public static final int CHANNELS = 2;
    public static final int MAX_VOICES = 32;
    private static final int MIX_FRAMES = 512;

    private final List<Voice> voices = new ArrayList<>();
    private final Supplier<PureAudioSink> sinkFactory;
    private Thread mixerThread;
    private volatile boolean stopRequested;

    public AudioMixer() {
        this(() -> PureAudioSink.open(SAMPLE_RATE, CHANNELS));
    }

    public AudioMixer(Supplier<PureAudioSink> sinkFactory) {
        this.sinkFactory = sinkFactory;
    }

    public synchronized void play(Object owner, float[] pcm, int frames, int channels, int sampleRate,
            double volume, double balance, double rate, double pan,
            int loopCount, int priority) {
        if (frames <= 0 || channels <= 0 || sampleRate <= 0) {
            return;
        }
        if (voices.size() >= MAX_VOICES) {
            Voice lowest = voices.stream().min(Comparator.comparingInt(v -> v.priority)).orElse(null);
            if (lowest != null && lowest.priority <= priority) {
                voices.remove(lowest);
            } else {
                return;
            }
        }
        // Wait briefly only if an active mixer exists; otherwise caller can verify immediately.
        Voice voice = new Voice(owner, pcm, frames, channels, sampleRate, volume, balance, rate, pan, loopCount,
                priority);
        voices.add(voice);
        ensureThread();
    }

    public synchronized boolean isPlaying(Object owner) {
        for (Voice v : voices) {
            if (v.owner == owner) {
                return true;
            }
        }
        return false;
    }

    public synchronized void stop(Object owner) {
        voices.removeIf(v -> v.owner == owner);
    }

    public synchronized void stopAll() {
        voices.clear();
    }

    public synchronized int activeVoiceCount() {
        return voices.size();
    }

    /// Renders {@code frameCount} stereo frames directly into {@code output} (used by unit tests and mixer loop).
    public synchronized int mixInto(float[] output, int frameCount) {
        java.util.Arrays.fill(output, 0, frameCount * CHANNELS, 0.0f);
        if (voices.isEmpty()) {
            return 0;
        }
        int mixed = 0;
        Iterator<Voice> it = voices.iterator();
        while (it.hasNext()) {
            Voice v = it.next();
            if (!v.mix(output, frameCount)) {
                it.remove();
            }
            mixed++;
        }
        for (int i = 0; i < frameCount * CHANNELS; i++) {
            float s = output[i];
            if (s > 1.0f)
                output[i] = 1.0f;
            else if (s < -1.0f)
                output[i] = -1.0f;
        }
        return mixed;
    }

    private void ensureThread() {
        if (mixerThread != null && mixerThread.isAlive()) {
            return;
        }
        stopRequested = false;
        mixerThread = Thread.ofPlatform().daemon(true).name("PureFX-AudioClip-Mixer").start(this::runLoop);
    }

    private void runLoop() {
        float[] buffer = new float[MIX_FRAMES * CHANNELS];
        try (PureAudioSink sink = sinkFactory.get()) {
            long idleSince = -1L;
            while (!stopRequested) {
                int count = mixInto(buffer, MIX_FRAMES);
                if (count == 0) {
                    if (idleSince < 0) {
                        idleSince = System.nanoTime();
                    } else if (System.nanoTime() - idleSince > 2_000_000_000L) {
                        break;
                    }
                    try {
                        Thread.sleep(5);
                    } catch (InterruptedException e) {
                        break;
                    }
                    continue;
                }
                idleSince = -1L;
                sink.write(buffer, 0, MIX_FRAMES);
            }
        } catch (Throwable ignored) {
            // Audio device failures must not crash the application.
        }
    }

    private static final class Voice {
        final Object owner;
        final float[] pcm;
        final int frames;
        final int channels;
        final double step;
        final double volume;
        final double balance;
        final double pan;
        final int priority;
        int remainingLoops; // -1 = indefinite
        double position;

        Voice(Object owner, float[] pcm, int frames, int channels, int sampleRate,
                double volume, double balance, double rate, double pan, int loopCount, int priority) {
            this.owner = owner;
            this.pcm = pcm;
            this.frames = frames;
            this.channels = channels;
            this.step = (sampleRate / (double) SAMPLE_RATE) * Math.clamp(rate, 0.125, 8.0);
            this.volume = Math.clamp(volume, 0.0, 1.0);
            this.balance = Math.clamp(balance, -1.0, 1.0);
            this.pan = Math.clamp(pan, -1.0, 1.0);
            this.remainingLoops = loopCount < 0 ? -1 : loopCount;
            this.priority = priority;
        }

        boolean mix(float[] out, int outFrames) {
            double leftBal = balance > 0.0 ? 1.0 - balance : 1.0;
            double rightBal = balance < 0.0 ? 1.0 + balance : 1.0;
            double lToL = pan <= 0.0 ? 1.0 : 1.0 - pan;
            double lToR = pan <= 0.0 ? 0.0 : pan;
            double rToL = pan >= 0.0 ? 0.0 : -pan;
            double rToR = pan >= 0.0 ? 1.0 : 1.0 + pan;
            for (int f = 0; f < outFrames; f++) {
                if (position >= frames) {
                    if (remainingLoops == -1) {
                        position %= frames;
                    } else if (remainingLoops > 0) {
                        remainingLoops--;
                        position -= frames;
                    } else {
                        return false;
                    }
                }
                int i0 = Math.min((int) position, frames - 1);
                int i1 = Math.min(i0 + 1, frames - 1);
                float frac = (float) (position - i0);
                double l = pcm[i0 * channels] + (pcm[i1 * channels] - pcm[i0 * channels]) * frac;
                double r = channels > 1
                        ? pcm[i0 * channels + 1] + (pcm[i1 * channels + 1] - pcm[i0 * channels + 1]) * frac
                        : l;
                l *= volume * leftBal;
                r *= volume * rightBal;
                // Mono sources pan by shifting gain rather than summing both copies into one channel.
                if (channels == 1) {
                    out[f * 2] += (float) (l * (pan <= 0.0 ? 1.0 : 1.0 - pan));
                    out[f * 2 + 1] += (float) (r * (pan >= 0.0 ? 1.0 : 1.0 + pan));
                } else {
                    out[f * 2] += (float) (l * lToL + r * rToL);
                    out[f * 2 + 1] += (float) (l * lToR + r * rToR);
                }
                position += step;
            }
            return true;
        }
    }
}
