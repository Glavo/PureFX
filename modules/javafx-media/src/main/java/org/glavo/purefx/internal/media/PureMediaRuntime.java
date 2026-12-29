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
import com.sun.media.jfxmedia.Media;
import com.sun.media.jfxmedia.MediaError;
import com.sun.media.jfxmedia.MediaException;
import com.sun.media.jfxmedia.MediaPlayer;
import com.sun.media.jfxmedia.MetadataParser;
import com.sun.media.jfxmedia.events.MediaErrorListener;
import com.sun.media.jfxmedia.events.MetadataListener;
import com.sun.media.jfxmedia.locator.Locator;
import java.io.IOException;
import java.lang.ref.Cleaner;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.glavo.purefx.internal.media.dsp.AudioMixer;
import org.glavo.purefx.internal.media.dsp.WavAiffBackendProvider;

/// Central runtime backing {@code com.sun.media.jfxmedia.MediaManager} and {@code AudioClip}.
public final class PureMediaRuntime {
    private static final Cleaner CLEANER = Cleaner.create();
    private static final PureMediaRuntime DEFAULT = new PureMediaRuntime();

    private final List<WeakReference<MediaErrorListener>> errorListeners = new CopyOnWriteArrayList<>();
    private final List<WeakReference<MediaPlayer>> activePlayers = new CopyOnWriteArrayList<>();
    private final AudioMixer audioMixer = new AudioMixer();

    private volatile String cachedBackendProperty;
    private volatile List<PureMediaBackend> cachedBackends;

    public static PureMediaRuntime getDefault() {
        return DEFAULT;
    }

    private PureMediaRuntime() {}

    /// Discovers active backends honoring {@code -Dpurefx.media.backend}.
    public List<PureMediaBackend> activeBackends() {
        String requested = System.getProperty("purefx.media.backend", "auto").strip().toLowerCase(Locale.ROOT);
        if ("auto".equals(requested) && "web".equalsIgnoreCase(System.getProperty("glass.platform", "").strip()))
            requested = "wav,synthetic";
        List<PureMediaBackend> current = cachedBackends;
        if (current != null && Objects.equals(requested, cachedBackendProperty)) {
            return current;
        }
        synchronized (this) {
            if (cachedBackends != null && Objects.equals(requested, cachedBackendProperty)) {
                return cachedBackends;
            }
            List<PureMediaBackend> resolved = resolveBackends(requested);
            cachedBackendProperty = requested;
            cachedBackends = resolved;
            return resolved;
        }
    }

    /// Invalidates the cached backend list after a property change (used by tests).
    public synchronized void resetBackends() {
        cachedBackendProperty = null;
        cachedBackends = null;
    }

    private static List<PureMediaBackend> resolveBackends(String requested) {
        if ("none".equals(requested)) {
            return List.of();
        }
        List<PureMediaBackendProvider> candidates = builtInProviders();
        for (PureMediaBackendProvider ext : ServiceLoader.load(PureMediaBackendProvider.class)) {
            candidates.add(ext);
        }

        List<String> order = "auto".equals(requested)
                ? defaultOrder()
                : Arrays.stream(requested.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();

        List<PureMediaBackend> active = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String id : order) {
            for (PureMediaBackendProvider provider : candidates) {
                if (provider.id().equalsIgnoreCase(id) && seen.add(provider.id())) {
                    safeCreate(provider).ifPresent(active::add);
                }
            }
        }
        if ("auto".equals(requested)) {
            for (PureMediaBackendProvider provider : candidates) {
                if (seen.add(provider.id())) {
                    safeCreate(provider).ifPresent(active::add);
                }
            }
        }
        return List.copyOf(active);
    }

    private static java.util.Optional<PureMediaBackend> safeCreate(PureMediaBackendProvider provider) {
        try {
            return provider.create();
        } catch (RuntimeException | LinkageError unavailable) {
            System.getLogger("javafx.media").log(System.Logger.Level.DEBUG,
                    "Backend unavailable: " + provider.id(), unavailable);
            return java.util.Optional.empty();
        }
    }

    private static List<PureMediaBackendProvider> builtInProviders() {
        List<PureMediaBackendProvider> list = new ArrayList<>();
        list.add(new org.glavo.purefx.internal.media.system.SystemMediaProviders.MediaFoundation());
        list.add(new org.glavo.purefx.internal.media.system.SystemMediaProviders.AVFoundation());
        list.add(new org.glavo.purefx.internal.media.system.SystemMediaProviders.GStreamer());
        list.add(new WavAiffBackendProvider());
        list.add(new org.glavo.purefx.internal.media.system.SystemMediaProviders.FFmpeg());
        list.add(new SyntheticMediaProvider());
        return list;
    }

    private static List<String> defaultOrder() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return List.of("mf", "wav", "ffmpeg");
        }
        if (os.contains("mac")) {
            return List.of("avfoundation", "wav", "ffmpeg");
        }
        return List.of("gstreamer", "wav", "ffmpeg");
    }

    public String[] getSupportedContentTypes() {
        Set<String> types = new LinkedHashSet<>();
        for (PureMediaBackend backend : activeBackends()) {
            types.addAll(backend.supportedContentTypes());
        }
        return types.toArray(String[]::new);
    }

    public boolean canPlayContentType(String contentType) {
        String normalized = contentType.toLowerCase(Locale.ROOT);
        int semi = normalized.indexOf(';');
        if (semi > 0) {
            normalized = normalized.substring(0, semi).trim();
        }
        for (PureMediaBackend backend : activeBackends()) {
            if (backend.supportsContentType(normalized)) {
                return true;
            }
        }
        return false;
    }

    public boolean canPlayProtocol(String protocol) {
        String normalized = protocol.toLowerCase(Locale.ROOT);
        for (PureMediaBackend backend : activeBackends()) {
            if (backend.supportsProtocol(normalized)) {
                return true;
            }
        }
        return false;
    }

    public boolean isVirtualProtocol(String protocol) {
        String normalized = protocol.toLowerCase(Locale.ROOT);
        for (PureMediaBackend backend : activeBackends()) {
            if (backend.isVirtualProtocol(normalized)) {
                return true;
            }
        }
        return false;
    }

    public String probeVirtualContentType(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        for (PureMediaBackend backend : activeBackends()) {
            if (backend.isVirtualProtocol(scheme)) {
                return backend.probeVirtualContentType(uri);
            }
        }
        return Locator.DEFAULT_CONTENT_TYPE;
    }

    public PureMediaBackend selectBackend(PureMediaSource source) throws MediaException {
        String scheme = source.scheme();
        String type = source.contentType().toLowerCase(Locale.ROOT);
        int semi = type.indexOf(';');
        if (semi > 0) {
            type = type.substring(0, semi).trim();
        }
        for (PureMediaBackend backend : activeBackends()) {
            if (backend.supportsProtocol(scheme) && backend.supportsContentType(type)) {
                return backend;
            }
        }
        throw new MediaException("Media unsupported: " + source.uri() + " (" + type + ")",
                null, MediaError.ERROR_LOCATOR_UNSUPPORTED_MEDIA_FORMAT);
    }

    public MetadataParser getMetadataParser(Locator locator) {
        return new SimpleMetadataParser(this, locator);
    }

    public Media getMedia(Locator locator) {
        return new PureMedia(locator);
    }

    public MediaPlayer getPlayer(Locator locator) {
        PureMediaSource source = sourceFrom(locator);
        PureMediaBackend backend = selectBackend(source);
        PureMedia media = new PureMedia(locator);
        PureMediaPlayer player = new PureMediaPlayer(this, media, source, backend);
        activePlayers.removeIf(ref -> ref.get() == null);
        activePlayers.add(new WeakReference<>(player));
        return player;
    }

    static PureMediaSource sourceFrom(Locator locator) {
        String contentType = locator.getContentType();
        if (contentType == null || contentType.isEmpty()) {
            contentType = PureMediaUtils.filenameToContentType(locator.getURI());
        }
        return new PureMediaSource(locator.getURI(), contentType, locator.getContentLength());
    }

    public void addMediaErrorListener(MediaErrorListener listener) {
        errorListeners.add(new WeakReference<>(listener));
    }

    public void removeMediaErrorListener(MediaErrorListener listener) {
        errorListeners.removeIf(ref -> {
            MediaErrorListener existing = ref.get();
            return existing == null || existing == listener;
        });
    }

    boolean notifyError(Object source, int errorCode, String message) {
        boolean any = false;
        for (WeakReference<MediaErrorListener> ref : errorListeners) {
            MediaErrorListener listener = ref.get();
            if (listener == null) {
                errorListeners.remove(ref);
            } else {
                listener.onError(source, errorCode, message);
                any = true;
            }
        }
        return any;
    }

    public void registerMediaPlayerForDispose(Object owner, MediaPlayer player) {
        if (owner == null || player == null) {
            return;
        }
        CLEANER.register(owner, player::dispose);
    }

    void unregisterPlayer(MediaPlayer player) {
        activePlayers.removeIf(ref -> {
            MediaPlayer existing = ref.get();
            return existing == null || existing == player;
        });
    }

    public List<MediaPlayer> getAllMediaPlayers() {
        List<MediaPlayer> list = new ArrayList<>();
        for (WeakReference<MediaPlayer> ref : activePlayers) {
            MediaPlayer player = ref.get();
            if (player == null) {
                activePlayers.remove(ref);
            } else {
                list.add(player);
            }
        }
        return list;
    }

    public AudioMixer audioMixer() {
        return audioMixer;
    }

    public AudioClip loadAudioClip(URI source) throws IOException {
        return PureAudioClip.load(this, source);
    }

    public AudioClip createAudioClip(byte[] data, int dataOffset, int sampleCount,
            int sampleFormat, int channels, int sampleRate) {
        return PureAudioClip.create(audioMixer, data, dataOffset, sampleCount, sampleFormat, channels, sampleRate);
    }

    public void stopAllAudioClips() {
        audioMixer.stopAll();
    }

    private static final class SimpleMetadataParser implements MetadataParser {
        private final PureMediaRuntime runtime;
        private final Locator locator;
        private final List<MetadataListener> listeners = new CopyOnWriteArrayList<>();
        private volatile boolean stopped;

        SimpleMetadataParser(PureMediaRuntime runtime, Locator locator) {
            this.runtime = runtime;
            this.locator = locator;
        }

        @Override
        public void addListener(MetadataListener listener) {
            if (listener != null) {
                listeners.add(listener);
            }
        }

        @Override
        public void removeListener(MetadataListener listener) {
            listeners.remove(listener);
        }

        @Override
        public void startParser() {
            if (stopped) {
                return;
            }
            PureMediaSource source = sourceFrom(locator);
            Thread.ofPlatform().daemon(true).name("PureFX-MetadataParser").start(() -> {
                if (stopped) {
                    return;
                }
                Map<String, Object> metadata = Map.of();
                try {
                    PureMediaBackend backend = runtime.selectBackend(source);
                    metadata = backend.parseMetadata(source);
                } catch (RuntimeException ignored) {
                    // Metadata parsing is best-effort; playback reports fatal media errors.
                }
                if (!stopped && !metadata.isEmpty()) {
                    for (MetadataListener listener : listeners) {
                        listener.onMetadata(metadata);
                    }
                }
            });
        }

        @Override
        public void stopParser() {
            stopped = true;
            listeners.clear();
        }
    }
}
