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

/// Audio-PTS anchored master clock with monotonic wall-clock fallback for video-only or null-sink playback.
public final class MasterClock {
    private double anchorPtsSeconds;
    private long anchorNanos;
    private double rate = 1.0;
    private boolean playing;
    private boolean audioDriven;
    private double audioPtsSeconds;

    public synchronized void start(double startPtsSeconds, double rate) {
        this.anchorPtsSeconds = Math.max(0.0, startPtsSeconds);
        this.audioPtsSeconds = this.anchorPtsSeconds;
        this.anchorNanos = System.nanoTime();
        this.rate = Math.clamp(rate, 0.0, 8.0);
        this.playing = true;
    }

    public synchronized void pause() {
        if (!playing) {
            return;
        }
        this.anchorPtsSeconds = currentTimeSeconds();
        this.playing = false;
    }

    public synchronized void resume() {
        if (playing) {
            return;
        }
        this.anchorNanos = System.nanoTime();
        this.playing = true;
    }

    public synchronized void setRate(double newRate) {
        this.anchorPtsSeconds = currentTimeSeconds();
        this.anchorNanos = System.nanoTime();
        this.rate = Math.clamp(newRate, 0.0, 8.0);
    }

    public synchronized void seek(double ptsSeconds) {
        this.anchorPtsSeconds = Math.max(0.0, ptsSeconds);
        this.audioPtsSeconds = this.anchorPtsSeconds;
        this.anchorNanos = System.nanoTime();
    }

    public synchronized void setAudioDriven(boolean audioDriven) {
        if (this.audioDriven == audioDriven) {
            return;
        }
        this.anchorPtsSeconds = currentTimeSeconds();
        this.anchorNanos = System.nanoTime();
        this.audioDriven = audioDriven;
    }

    public synchronized void updateAudioPts(double ptsSeconds, double latencySeconds) {
        this.audioPtsSeconds = Math.max(0.0, ptsSeconds - Math.max(0.0, latencySeconds));
        this.anchorPtsSeconds = this.audioPtsSeconds;
        this.anchorNanos = System.nanoTime();
    }

    public synchronized double currentTimeSeconds() {
        if (!playing || rate <= 0.0) {
            return anchorPtsSeconds;
        }
        if (audioDriven) {
            return audioPtsSeconds;
        }
        double elapsed = (System.nanoTime() - anchorNanos) / 1_000_000_000.0;
        return anchorPtsSeconds + Math.max(0.0, elapsed) * rate;
    }

    public synchronized boolean isPlaying() {
        return playing;
    }

    public synchronized double rate() {
        return rate;
    }
}
