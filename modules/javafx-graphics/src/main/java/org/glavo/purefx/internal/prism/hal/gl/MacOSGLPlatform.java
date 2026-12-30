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

package org.glavo.purefx.internal.prism.hal.gl;

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// AppKit owns the views. One NSOpenGLContext owns all device objects.
final class MacOSGLPlatform implements GLPlatform {
    private static final int NS_OPENGL_PFA_OPENGL_PROFILE = 99;
    private static final int NS_OPENGL_PROFILE_4_1_CORE = 0x4100;
    private static final int NS_OPENGL_PROFILE_LEGACY = 0x1000;
    private static final int NS_OPENGL_PROFILE_3_2_CORE = 0x3200;
    private static final int NS_OPENGL_CP_SWAP_INTERVAL = 222;
    private static final SymbolLookup OPEN_GL = SymbolLookup.libraryLookup(
            "/System/Library/Frameworks/OpenGL.framework/OpenGL", Arena.global());

    private final MemorySegment context;
    private MemorySegment currentView = NULL;
    private int interval = -1;
    private boolean closed;

    MacOSGLPlatform() {
        try (var pool = pool(); var arena = Arena.ofConfined()) {
            var format = format(arena, NS_OPENGL_PROFILE_4_1_CORE);
            if (format.address() == 0)
                format = format(arena, NS_OPENGL_PROFILE_3_2_CORE);
            if (format.address() == 0)
                format = format(arena, NS_OPENGL_PROFILE_LEGACY);
            if (format.address() == 0)
                throw new UnsupportedOperationException("No NSOpenGLPixelFormat");
            try {
                context = ptr(ptr(cls("NSOpenGLContext"), "alloc"), "initWithFormat:shareContext:", format, NULL);
            } finally {
                send(format, "release");
            }
            if (context.address() == 0)
                throw new UnsupportedOperationException("Cannot create NSOpenGLContext");
            try {
                send(context, "makeCurrentContext");
                if (ptr(cls("NSOpenGLContext"), "currentContext").address() != context.address())
                    throw new IllegalStateException("Cannot bind NSOpenGLContext");
            } catch (Throwable failure) {
                close();
                throw failure;
            }
        }
    }

    private static MemorySegment format(Arena arena, int profile) {
        // Accelerated, double-buffered RGBA8. Depth and multisampling live in FBOs.
        var attributes = arena.allocateFrom(JAVA_INT, NS_OPENGL_PFA_OPENGL_PROFILE, profile,
                73, 5, 8, 24, 11, 8, 0);
        return ptr(ptr(cls("NSOpenGLPixelFormat"), "alloc"), "initWithAttributes:", attributes);
    }

    @Override
    public MemorySegment procAddress(String name) {
        return OPEN_GL.find(name).orElse(NULL);
    }

    @Override
    public boolean isGLES() {
        return false;
    }

    @Override
    public String platformName() {
        return "NSOpenGL";
    }

    @Override
    public void makeDeviceContextCurrent() {
        if (closed)
            throw new IllegalStateException("NSOpenGLContext is closed");
        if (currentView.address() != 0) {
            try (var pool = pool()) {
                send(context, "clearDrawable");
                currentView = NULL;
            }
        }
    }

    @Override
    public NativeSurface createSurface(NativeHandleCapability handles, int width, int height) {
        if ((handles.nativeSurfaceKind() != NativeSurfaceKind.MACOS_CALAYER
                && handles.nativeSurfaceKind() != NativeSurfaceKind.MACOS_NSVIEW) || handles.nativeViewHandle() == 0)
            throw new IllegalArgumentException("Missing NSView");
        var view = ptr(MemorySegment.ofAddress(handles.nativeViewHandle()), "retain");
        return new NativeSurface() {
            private boolean released;
            private boolean dirty = true;

            @Override
            public void makeCurrent() {
                if (closed || released)
                    throw new IllegalStateException("NSOpenGL surface is closed");
                if (currentView.address() == view.address() && !dirty)
                    return;
                try (var pool = pool()) {
                    if (view.address() != currentView.address()) {
                        send(context, "setView:", view);
                        send(context, "makeCurrentContext");
                        currentView = view;
                    }
                    send(context, "update");
                    dirty = false;
                }
            }

            @Override
            public void resize(int width, int height) {
                dirty = true;
            }

            @Override
            public void swapBuffers(boolean vsync) {
                try (var pool = pool()) {
                    int requested = vsync ? 1 : 0;
                    if (requested != interval) {
                        try (var arena = Arena.ofConfined()) {
                            msg("vpi", context, "setValues:forParameter:", arena.allocateFrom(JAVA_INT, requested),
                                    NS_OPENGL_CP_SWAP_INTERVAL);
                        }
                        interval = requested;
                    }
                    send(context, "flushBuffer");
                }
            }

            @Override
            public void close() {
                if (released)
                    return;
                released = true;
                if (!closed && currentView.address() == view.address())
                    makeDeviceContextCurrent();
                send(view, "release");
            }
        };
    }

    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        try (var pool = pool()) {
            send(cls("NSOpenGLContext"), "clearCurrentContext");
            send(context, "clearDrawable");
            send(context, "release");
        }
    }
}
