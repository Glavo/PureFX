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

package org.glavo.purefx.internal.glass.sdl;

import org.glavo.purefx.internal.glass.base.geometry.IntRect;
import org.glavo.purefx.internal.glass.base.geometry.Rect;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.spi.surface.CursorShape;
import org.glavo.purefx.internal.glass.spi.surface.WindowSurface;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.sdl.SDL.*;

@SuppressWarnings("restricted")
public final class SDLPlatformHost implements PlatformHost, DisplayTopologyCapability, DesktopLaunchCapability {
    private static final int INIT_VIDEO = 0x20;
    private static final String QUIT_HINT = "SDL_QUIT_ON_LAST_WINDOW_CLOSE";
    private final String previousQuitHint;
    private final boolean changedQuitHint;
    private final SDLEventLoop loop;
    private final SDLClipboard clipboard = new SDLClipboard();
    private final Map<Integer, MemorySegment> cursors = new HashMap<>();
    final Map<Integer, SDLWindow> windows = new LinkedHashMap<>();
    private List<DisplayInfo> displays;
    private Runnable topologyChanged;
    private boolean closed;

    public SDLPlatformHost() {
        if (ADDRESS.byteSize() != 8) {
            throw new UnsupportedOperationException("SDL desktop requires a 64-bit JVM");
        }
        int version = SDL_GetVersion.number();
        if (version < 3_002_000 || version >= 4_000_000) {
            throw new UnsupportedOperationException("SDL 3.2 or newer required, found " + version);
        }
        SDL_SetMainReady.call();
        SDL_InitSubSystem.check(INIT_VIDEO);
        try {
            loop = new SDLEventLoop(this);
            displays = readDisplays();
            // JavaFX delivers a cancellable close request for each window.
            try (Arena arena = Arena.ofConfined()) {
                var name = arena.allocateFrom(QUIT_HINT);
                var value = SDL_GetHint.pointer(name);
                previousQuitHint = value.address() == 0 ? null : string(value);
                changedQuitHint = SDL_SetHint.ok(name, arena.allocateFrom("0"));
            }
        } catch (RuntimeException | Error failure) {
            SDL_QuitSubSystem.call(INIT_VIDEO);
            throw failure;
        }
    }

    @Override
    public String name() {
        return "sdl";
    }

    @Override
    public HostEventLoop eventLoop() {
        return loop;
    }

    @Override
    public long nanoTime() {
        return System.nanoTime();
    }

    @Override
    public WindowSurface createWindow(WindowDescriptor descriptor) {
        if (closed || !loop.isPlatformThread()) {
            throw new IllegalStateException("SDL window creation requires the active platform thread");
        }
        return new SDLWindow(this, descriptor);
    }

    @Override
    public <C> C queryCapability(Class<C> type) {
        if (type.isInstance(clipboard)) {
            return type.cast(clipboard);
        }
        return type.isInstance(this) ? type.cast(this) : null;
    }

    @Override
    public List<DisplayInfo> displays() {
        return displays;
    }

    @Override
    public void setListener(Runnable listener) {
        topologyChanged = listener;
    }

    private static Rect bounds(MemorySegment rect) {
        return new Rect(rect.get(JAVA_INT, 0), rect.get(JAVA_INT, 4), rect.get(JAVA_INT, 8), rect.get(JAVA_INT, 12));
    }

    private static List<DisplayInfo> readDisplays() {
        try (Arena arena = Arena.ofConfined()) {
            var count = arena.allocate(JAVA_INT);
            var rect = arena.allocate(16, 4);
            var ids = SDL_GetDisplays.require(count);
            try {
                int n = count.get(JAVA_INT, 0);
                var result = new ArrayList<DisplayInfo>(n);
                var list = ids.reinterpret(4L * n);
                for (int i = 0; i < n; i++) {
                    int id = list.getAtIndex(JAVA_INT, i);
                    SDL_GetDisplayBounds.check(id, rect);
                    Rect screen = bounds(rect);
                    Rect work = SDL_GetDisplayUsableBounds.ok(id, rect) ? bounds(rect) : screen;
                    var mode = SDL_GetDesktopDisplayMode.pointer(id);
                    float scale = mode.address() == 0 ? 1 : mode.reinterpret(20).get(JAVA_FLOAT, 16);
                    if (!(scale > 0 && Float.isFinite(scale))) {
                        scale = 1;
                    }
                    var physical = new IntRect(Math.round(screen.x() * scale), Math.round(screen.y() * scale),
                            Math.round(screen.width() * scale), Math.round(screen.height() * scale));
                    result.add(new DisplayInfo(id, string(SDL_GetDisplayName.pointer(id)), i == 0, screen,
                            work.isEmpty() ? screen : work, physical, scale));
                }
                if (result.isEmpty()) {
                    throw new IllegalStateException("SDL found no displays");
                }
                return List.copyOf(result);
            } finally {
                SDL_free.call(ids);
            }
        }
    }

    void dispatch(int type, MemorySegment event) {
        if (type == 0x100) { // SDL_EVENT_QUIT
            for (var window : List.copyOf(windows.values()).reversed()) {
                if (!(window instanceof SDLPopup)) {
                    window.requestClose();
                }
            }
        } else if (type >= 0x151 && type <= 0x157) {
            displays = readDisplays();
            if (topologyChanged != null) {
                topologyChanged.run();
            }
        } else if (type == 0x900) {
            clipboard.changed(event.get(JAVA_BYTE, 16) != 0);
        } else if (type >= 0x202 && type <= 0x403) {
            var window = windows.get(event.get(JAVA_INT, 16));
            if (window != null) {
                window.dispatch(type, event);
            }
        }
    }

    void cursor(CursorShape shape) {
        if (shape == CursorShape.NONE) {
            SDL_HideCursor.call();
            return;
        }
        int id = switch (shape) {
            case TEXT -> 1;
            case WAIT -> 2;
            case CROSSHAIR -> 3;
            case PROGRESS -> 4;
            case RESIZE_NWSE -> 5;
            case RESIZE_NESW -> 6;
            case RESIZE_EW -> 7;
            case RESIZE_NS -> 8;
            case MOVE, GRABBING -> 9;
            case NOT_ALLOWED -> 10;
            case POINTER, GRAB -> 11;
            default -> 0;
        };
        var cursor = cursors.computeIfAbsent(id, key -> SDL_CreateSystemCursor.pointer(key));
        if (cursor.address() != 0) {
            SDL_SetCursor.call(cursor);
        }
        SDL_ShowCursor.call();
    }

    @Override
    public CompletableFuture<Boolean> openURI(URI uri) {
        return open(DesktopLaunchCapability.validateExternalURI(uri));
    }

    @Override
    public CompletableFuture<Boolean> openPath(Path path) {
        return open(DesktopLaunchCapability.validateLocalPath(path).toUri());
    }

    @Override
    public CompletableFuture<Boolean> revealInFileManager(Path path) {
        var file = DesktopLaunchCapability.validateLocalPath(path);
        return openPath(file.getParent() == null ? file : file.getParent());
    }

    private CompletableFuture<Boolean> open(URI uri) {
        try (Arena arena = Arena.ofConfined()) {
            return CompletableFuture.completedFuture(SDL_OpenURL.ok(arena.allocateFrom(uri.toASCIIString())));
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        loop.requestExit();
        try {
            for (var window : List.copyOf(windows.values()).reversed()) {
                window.close();
            }
            for (var cursor : cursors.values()) {
                if (cursor.address() != 0) {
                    SDL_DestroyCursor.call(cursor);
                }
            }
            if (changedQuitHint) {
                try (Arena arena = Arena.ofConfined()) {
                    var name = arena.allocateFrom(QUIT_HINT);
                    if (previousQuitHint == null) {
                        SDL_ResetHint.call(name);
                    } else {
                        SDL_SetHint.call(name, arena.allocateFrom(previousQuitHint));
                    }
                }
            }
        } finally {
            SDL_QuitSubSystem.call(INIT_VIDEO);
        }
    }
}
