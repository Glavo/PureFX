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

import java.util.Optional;
import org.glavo.purefx.internal.media.PureMediaBackend;
import org.glavo.purefx.internal.media.PureMediaBackendProvider;

/// Registry wrappers exposing system FFM media backends to {@code PureMediaRuntime}.
public final class SystemMediaProviders {
    private SystemMediaProviders() {}

    public static final class MediaFoundation implements PureMediaBackendProvider {
        @Override
        public String id() {
            return "mf";
        }

        @Override
        public Optional<PureMediaBackend> create() {
            return MediaFoundationBackend.create();
        }
    }

    public static final class AVFoundation implements PureMediaBackendProvider {
        @Override
        public String id() {
            return "avfoundation";
        }

        @Override
        public Optional<PureMediaBackend> create() {
            return AVFoundationBackend.create();
        }
    }

    public static final class GStreamer implements PureMediaBackendProvider {
        @Override
        public String id() {
            return "gstreamer";
        }

        @Override
        public Optional<PureMediaBackend> create() {
            return GStreamerBackend.create();
        }
    }

    public static final class FFmpeg implements PureMediaBackendProvider {
        @Override
        public String id() {
            return "ffmpeg";
        }

        @Override
        public Optional<PureMediaBackend> create() {
            return FFmpegBackend.create();
        }
    }
}
