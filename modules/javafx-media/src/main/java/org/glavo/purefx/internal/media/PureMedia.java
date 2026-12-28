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
import com.sun.media.jfxmedia.locator.Locator;
import com.sun.media.jfxmedia.track.Track;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// PureFX implementation of {@link Media} holding discovered tracks and markers.
public final class PureMedia extends Media {
    private final Map<String, Double> markers = new ConcurrentHashMap<>();

    public PureMedia(Locator locator) {
        super(locator);
    }

    @Override
    public void addMarker(String markerName, double presentationTime) {
        if (markerName == null || presentationTime < 0.0) {
            throw new IllegalArgumentException("Invalid marker");
        }
        markers.put(markerName, presentationTime);
    }

    @Override
    public double removeMarker(String markerName) {
        if (markerName == null) {
            throw new IllegalArgumentException("markerName == null");
        }
        Double removed = markers.remove(markerName);
        return removed == null ? -1.0 : removed;
    }

    @Override
    public void removeAllMarkers() {
        markers.clear();
    }

    @Override
    public Map<String, Double> getMarkers() {
        return markers.isEmpty() ? null : Collections.unmodifiableMap(Map.copyOf(markers));
    }

    /// Snapshot of currently registered markers for playback threshold checks.
    Map<String, Double> snapshotMarkers() {
        return Map.copyOf(markers);
    }

    void addTrackInternal(Track track) {
        addTrack(track);
    }
}
