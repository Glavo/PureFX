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

import com.sun.media.jfxmedia.AudioClip;
import com.sun.media.jfxmedia.MediaException;
import com.sun.media.jfxmedia.locator.Locator;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.NoSuchFileException;
import java.util.Arrays;
import org.glavo.purefx.internal.media.dsp.AiffDecoder;
import org.glavo.purefx.internal.media.dsp.AudioMixer;
import org.glavo.purefx.internal.media.dsp.LinearResampler;
import org.glavo.purefx.internal.media.dsp.WavDecoder;

/// In-memory pre-decoded {@link AudioClip} backed by {@link AudioMixer}.
public final class PureAudioClip extends AudioClip {
    private final AudioMixer mixer;
    private final float[] pcm;
    private final int frameCount;
    private final int channels;
    private final int sampleRate;

    private PureAudioClip(AudioMixer mixer, float[] pcm, int frameCount, int channels, int sampleRate) {
        this.mixer = mixer;
        this.pcm = pcm;
        this.frameCount = frameCount;
        this.channels = channels;
        this.sampleRate = sampleRate;
    }

    static PureAudioClip load(PureMediaRuntime runtime, URI source) throws IOException {
        try {
            Locator locator = new Locator(source);
            locator.init();
            PureMediaSource mediaSource = PureMediaRuntime.sourceFrom(locator);
            String type = mediaSource.contentType().toLowerCase(java.util.Locale.ROOT);
            if (type.contains("wav")) {
                byte[] bytes = mediaSource.readAllBytes();
                try (WavDecoder decoder = WavDecoder.parse(bytes)) {
                    float[] data = decoder.readAllFrames();
                    return new PureAudioClip(runtime.audioMixer(), data, data.length / decoder.channels(),
                            decoder.channels(), decoder.sampleRate());
                }
            }
            if (type.contains("aiff")) {
                byte[] bytes = mediaSource.readAllBytes();
                try (AiffDecoder decoder = AiffDecoder.parse(bytes)) {
                    float[] data = decoder.readAllFrames();
                    return new PureAudioClip(runtime.audioMixer(), data, data.length / decoder.channels(),
                            decoder.channels(), decoder.sampleRate());
                }
            }
            PureMediaBackend backend = runtime.selectBackend(mediaSource);
            try (PureMediaDecoder decoder = backend.openDecoder(mediaSource)) {
                if (!decoder.hasAudio()) {
                    throw new MediaException("Media contains no audio track: " + source);
                }
                int channels = decoder.audioChannels();
                int sampleRate = decoder.audioSampleRate();
                java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
                float[] buffer = new float[0];
                int totalSamples = 0;
                PureMediaDecoder.AudioChunk chunk;
                while ((chunk = decoder.nextAudioPcm()) != null) {
                    int n = chunk.frameCount() * chunk.channels();
                    if (totalSamples + n > buffer.length) {
                        buffer = Arrays.copyOf(buffer, Math.max(totalSamples + n, Math.max(4096, buffer.length * 2)));
                    }
                    System.arraycopy(chunk.samples(), 0, buffer, totalSamples, n);
                    totalSamples += n;
                    channels = chunk.channels();
                    sampleRate = chunk.sampleRate();
                }
                float[] pcm = Arrays.copyOf(buffer, totalSamples);
                return new PureAudioClip(runtime.audioMixer(), pcm, totalSamples / Math.max(1, channels),
                        Math.max(1, channels), Math.max(1, sampleRate));
            }
        } catch (NoSuchFileException e) {
            throw new FileNotFoundException(e.getMessage());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(e);
        }
    }

    static PureAudioClip create(AudioMixer mixer, byte[] data, int dataOffset, int sampleCount,
            int sampleFormat, int channels, int sampleRate) {
        if (data == null || dataOffset < 0 || sampleCount < 0 || channels <= 0 || sampleRate <= 0) {
            throw new IllegalArgumentException("Invalid AudioClip PCM arguments");
        }
        int outChannels = Math.min(2, channels);
        int sampleBytes = switch (sampleFormat) {
            case SAMPLE_FORMAT_S8, SAMPLE_FORMAT_U8 -> 1;
            case SAMPLE_FORMAT_S16BE, SAMPLE_FORMAT_U16BE, SAMPLE_FORMAT_S16LE, SAMPLE_FORMAT_U16LE -> 2;
            case SAMPLE_FORMAT_S24BE, SAMPLE_FORMAT_U24BE, SAMPLE_FORMAT_S24LE, SAMPLE_FORMAT_U24LE -> 3;
            default -> throw new IllegalArgumentException("Unsupported sample format: " + sampleFormat);
        };
        int frames = sampleCount;
        long required = dataOffset + (long) frames * channels * sampleBytes;
        if (required > data.length) {
            throw new IllegalArgumentException("PCM buffer too short");
        }
        float[] pcm = new float[frames * outChannels];
        for (int f = 0; f < frames; f++) {
            for (int c = 0; c < outChannels; c++) {
                int p = dataOffset + (f * channels + c) * sampleBytes;
                pcm[f * outChannels + c] = decodePcmSample(data, p, sampleFormat);
            }
        }
        return new PureAudioClip(mixer, pcm, frames, outChannels, sampleRate);
    }

    private static float decodePcmSample(byte[] b, int p, int fmt) {
        return switch (fmt) {
            case SAMPLE_FORMAT_S8 -> b[p] / 128.0f;
            case SAMPLE_FORMAT_U8 -> ((b[p] & 0xff) - 128) / 128.0f;
            case SAMPLE_FORMAT_S16BE -> (short) (((b[p] & 0xff) << 8) | (b[p + 1] & 0xff)) / 32768.0f;
            case SAMPLE_FORMAT_U16BE -> ((((b[p] & 0xff) << 8) | (b[p + 1] & 0xff)) - 32768) / 32768.0f;
            case SAMPLE_FORMAT_S16LE -> (short) ((b[p] & 0xff) | ((b[p + 1] & 0xff) << 8)) / 32768.0f;
            case SAMPLE_FORMAT_U16LE -> (((b[p] & 0xff) | ((b[p + 1] & 0xff) << 8)) - 32768) / 32768.0f;
            case SAMPLE_FORMAT_S24BE -> ((b[p] << 16) | ((b[p + 1] & 0xff) << 8) | (b[p + 2] & 0xff)) / 8388608.0f;
            case SAMPLE_FORMAT_U24BE ->
                ((((b[p] & 0xff) << 16) | ((b[p + 1] & 0xff) << 8) | (b[p + 2] & 0xff)) - 8388608) / 8388608.0f;
            case SAMPLE_FORMAT_S24LE -> ((b[p] & 0xff) | ((b[p + 1] & 0xff) << 8) | (b[p + 2] << 16)) / 8388608.0f;
            case SAMPLE_FORMAT_U24LE ->
                (((b[p] & 0xff) | ((b[p + 1] & 0xff) << 8) | ((b[p + 2] & 0xff) << 16)) - 8388608) / 8388608.0f;
            default -> 0.0f;
        };
    }

    public int frameCount() {
        return frameCount;
    }

    public int channels() {
        return channels;
    }

    public int sampleRate() {
        return sampleRate;
    }

    public float[] pcmSamples() {
        return pcm.clone();
    }

    private PureAudioClip copyParamsTo(PureAudioClip target) {
        target.setPriority(clipPriority);
        target.setLoopCount(loopCount);
        target.setVolume(clipVolume);
        target.setBalance(clipBalance);
        target.setPlaybackRate(clipRate);
        target.setPan(clipPan);
        return target;
    }

    @Override
    public AudioClip createSegment(double startTime, double stopTime) {
        if (startTime < 0.0 || (stopTime >= 0.0 && stopTime < startTime)) {
            throw new IllegalArgumentException("Invalid segment time range");
        }
        int start = (int) Math.floor(startTime * sampleRate);
        int end = stopTime < 0.0 ? frameCount : (int) Math.ceil(stopTime * sampleRate);
        return createSegment(start, end);
    }

    @Override
    public AudioClip createSegment(int startSample, int endSample) {
        if (startSample < 0 || (endSample >= 0 && endSample < startSample)) {
            throw new IllegalArgumentException("Invalid segment sample range");
        }
        int start = Math.min(startSample, frameCount);
        int end = endSample < 0 ? frameCount : Math.min(endSample, frameCount);
        int len = Math.max(0, end - start);
        float[] slice = Arrays.copyOfRange(pcm, start * channels, (start + len) * channels);
        return copyParamsTo(new PureAudioClip(mixer, slice, len, channels, sampleRate));
    }

    @Override
    public AudioClip resample(int startSample, int endSample, int newSampleRate) {
        if (startSample < 0 || (endSample >= 0 && endSample < startSample) || newSampleRate <= 0) {
            throw new IllegalArgumentException("Invalid resample parameters");
        }
        int start = Math.min(startSample, frameCount);
        int end = endSample < 0 ? frameCount : Math.min(endSample, frameCount);
        int len = Math.max(0, end - start);
        float[] slice = Arrays.copyOfRange(pcm, start * channels, (start + len) * channels);
        float[] resampled = LinearResampler.resample(slice, len, channels, sampleRate, newSampleRate);
        return copyParamsTo(new PureAudioClip(mixer, resampled, resampled.length / channels, channels, newSampleRate));
    }

    @Override
    public AudioClip append(AudioClip clip) throws IOException {
        if (!(clip instanceof PureAudioClip other)) {
            throw new IllegalArgumentException("Unsupported AudioClip implementation");
        }
        int dstChannels = Math.max(this.channels, other.channels);
        float[] a = upmix(this.pcm, this.frameCount, this.channels, dstChannels);
        float[] bSrc = other.sampleRate == this.sampleRate
                ? other.pcm
                : LinearResampler.resample(other.pcm, other.frameCount, other.channels, other.sampleRate,
                        this.sampleRate);
        int bFrames = bSrc.length / other.channels;
        float[] b = upmix(bSrc, bFrames, other.channels, dstChannels);
        float[] combined = new float[a.length + b.length];
        System.arraycopy(a, 0, combined, 0, a.length);
        System.arraycopy(b, 0, combined, a.length, b.length);
        return copyParamsTo(
                new PureAudioClip(mixer, combined, this.frameCount + bFrames, dstChannels, this.sampleRate));
    }

    private static float[] upmix(float[] src, int frames, int srcCh, int dstCh) {
        if (srcCh == dstCh) {
            return src;
        }
        float[] out = new float[frames * dstCh];
        for (int f = 0; f < frames; f++) {
            float v = src[f * srcCh];
            for (int c = 0; c < dstCh; c++) {
                out[f * dstCh + c] = c < srcCh ? src[f * srcCh + c] : v;
            }
        }
        return out;
    }

    @Override
    public AudioClip flatten() {
        return this;
    }

    @Override
    public boolean isPlaying() {
        return mixer.isPlaying(this);
    }

    @Override
    public void play() {
        play(clipVolume, clipBalance, clipRate, clipPan, loopCount, clipPriority);
    }

    @Override
    public void play(double volume) {
        play(volume, clipBalance, clipRate, clipPan, loopCount, clipPriority);
    }

    @Override
    public void play(double volume, double balance, double rate, double pan, int loopCount, int priority) {
        mixer.play(this, pcm, frameCount, channels, sampleRate, volume, balance, rate, pan, loopCount, priority);
    }

    @Override
    public void stop() {
        mixer.stop(this);
    }
}
