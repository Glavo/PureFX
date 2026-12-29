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
import org.glavo.purefx.internal.glass.spi.surface.SoftwareFrame;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.purefx.internal.glass.sdl.SDL.*;

/// Borrows the current SDL window surface only until the next update or resize.
@SuppressWarnings("restricted")
final class SDLFrame implements SoftwareFrame {
    private static final boolean LITTLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int BGRA32 = LITTLE ? 0x16362004 : 0x16862004;
    static final int RGBA32 = LITTLE ? 0x16762004 : 0x16462004;

    private final Arena arena = Arena.ofConfined();
    private final MemorySegment window;
    private final MemorySegment surface;
    private final MemorySegment destination;
    private final MemorySegment pixels;
    private final int width, height, pitch, format;
    private final long id;
    private boolean locked;

    static SDLFrame acquire(MemorySegment window, int width, int height, long id) {
        // Public SDL_Surface prefix on 64-bit targets: flags, format, w, h, pitch, padding, pixels.
        var surface = SDL_GetWindowSurface.require(window).reinterpret(32);
        if (surface.get(JAVA_INT, 8) != width || surface.get(JAVA_INT, 12) != height) {
            return null;
        }
        return new SDLFrame(window, surface, width, height, id);
    }

    private SDLFrame(MemorySegment window, MemorySegment surface, int width, int height, long id) {
        this.window = window;
        this.surface = surface;
        this.width = width;
        this.height = height;
        this.id = id;
        try {
            SDL_LockSurface.check(surface);
            locked = true;
            pitch = surface.get(JAVA_INT, 16);
            format = surface.get(JAVA_INT, 4);
            destination = surface.get(ADDRESS, 24);
            if (destination.address() == 0 || pitch <= 0) {
                throw new IllegalStateException("Invalid SDL surface storage");
            }
            if (format == BGRA32 || LITTLE && format == 0x16161804) { // XRGB8888
                if (pitch < width * 4L) {
                    throw new IllegalStateException("Invalid SDL surface pitch");
                }
                pixels = destination.reinterpret((long) pitch * height, arena, null);
            } else {
                pixels = arena.allocate((long) width * height * 4, 4);
            }
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    @Override
    public MemorySegment pixels() {
        return pixels;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public int strideBytes() {
        return pixels.address() == destination.address() ? pitch : width * 4;
    }

    @Override
    public boolean bgraOrder() {
        return true;
    }

    @Override
    public long frameID() {
        return id;
    }

    @Override
    public void present() {
        present(new IntRect(0, 0, width, height));
    }

    @Override
    public void present(IntRect damage) {
        if (!locked) {
            throw new IllegalStateException("Frame already released");
        }
        if (pixels.address() != destination.address()) {
            SDL_ConvertPixels.check(width, height, BGRA32, pixels, width * 4, format, destination, pitch);
        }
        unlock();
        if (damage == null) {
            damage = new IntRect(0, 0, width, height);
        }
        if (damage.width() > 0 && damage.height() > 0) {
            var rect = arena.allocateFrom(JAVA_INT, damage.x(), damage.y(), damage.width(), damage.height());
            SDL_UpdateWindowSurfaceRects.check(window, rect, 1);
        }
    }

    private void unlock() {
        if (locked) {
            locked = false;
            SDL_UnlockSurface.call(surface);
        }
    }

    @Override
    public void close() {
        if (arena.scope().isAlive()) {
            unlock();
            arena.close();
        }
    }
}
