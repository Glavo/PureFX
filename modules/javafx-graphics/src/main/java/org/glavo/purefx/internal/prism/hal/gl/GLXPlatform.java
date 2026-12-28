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
import org.glavo.purefx.internal.glass.xdg.internal.XDGCall;

import java.lang.foreign.Arena;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.util.Map.entry;

/// GLX 1.3 fallback. The render thread owns its Xlib display and borrows XIDs from Glass.
final class GLXPlatform implements GLPlatform {
    private static final int GLX_DRAWABLE_TYPE = 0x8010;
    private static final int GLX_RENDER_TYPE = 0x8011;
    private static final int GLX_VISUAL_ID = 0x800b;
    private static final int GLX_PBUFFER_WIDTH = 0x8041;
    private static final int GLX_PBUFFER_HEIGHT = 0x8040;
    private static final int GLX_CONTEXT_MAJOR_VERSION_ARB = 0x2091;
    private static final int GLX_CONTEXT_MINOR_VERSION_ARB = 0x2092;
    private static final int GLX_CONTEXT_PROFILE_MASK_ARB = 0x9126;

    private final XDGCall x = XDGCall.loadAny(Arena.global(), List.of("libX11.so.6", "libX11.so"), Map.of(
            "XOpenDisplay", "pp", "XCloseDisplay", "ip", "XDefaultScreen", "ip", "XDefaultVisual", "ppi",
            "XVisualIDFromVisual", "lp", "XFree", "ip"));
    private final XDGCall glx = XDGCall.loadAny(Arena.global(), List.of("libGLX.so.0", "libGL.so.1"), Map.ofEntries(
            entry("glXQueryVersion", "ippp"), entry("glXQueryExtensionsString", "ppi"),
            entry("glXGetProcAddressARB", "pp"), entry("glXChooseFBConfig", "ppipp"),
            entry("glXGetFBConfigAttrib", "ippip"), entry("glXCreatePbuffer", "lppp"),
            entry("glXDestroyPbuffer", "vpl"), entry("glXCreateNewContext", "pppipi"),
            entry("glXDestroyContext", "vpp"), entry("glXMakeContextCurrent", "ipllp"),
            entry("glXSwapBuffers", "vpl")));
    private final MemorySegment display;
    private final MethodHandle interval;
    private MemorySegment context = NULL;
    private long pbuffer;
    private long current;
    private boolean closed;

    GLXPlatform() {
        display = x.p("XOpenDisplay", NULL);
        if (display.address() == 0)
            throw new UnsupportedOperationException("XOpenDisplay failed");
        try (var arena = Arena.ofConfined()) {
            int screen = x.i("XDefaultScreen", display);
            var major = arena.allocate(JAVA_INT);
            var minor = arena.allocate(JAVA_INT);
            if (glx.i("glXQueryVersion", display, major, minor) == 0
                    || major.get(JAVA_INT, 0) * 10 + minor.get(JAVA_INT, 0) < 13)
                throw new UnsupportedOperationException("GLX 1.3 required");
            var extensions = glx.p("glXQueryExtensionsString", display, screen);
            String names = extensions.address() == 0 ? "" : extensions.reinterpret(65536).getString(0);
            if (!names.contains("GLX_ARB_create_context_profile"))
                throw new UnsupportedOperationException("GLX_ARB_create_context_profile unavailable");
            var create = extension("glXCreateContextAttribsARB", "ppppip");
            if (create == null)
                throw new UnsupportedOperationException("glXCreateContextAttribsARB unavailable");
            interval = names.contains("GLX_EXT_swap_control") ? extension("glXSwapIntervalEXT", "vpli") : null;
            var config = selectConfig(arena, screen);
            pbuffer = glx.l("glXCreatePbuffer", display, config,
                    arena.allocateFrom(JAVA_INT, GLX_PBUFFER_WIDTH, 1, GLX_PBUFFER_HEIGHT, 1, 0));
            if (pbuffer == 0)
                throw new UnsupportedOperationException("GLX pbuffer unavailable");
            // Reject legacy drivers before requesting an unsupported profile via an asynchronous X request.
            context = glx.p("glXCreateNewContext", display, config, 0x8014, NULL, 1);
            bind(pbuffer);
            var getString = extension("glGetString", "pi");
            if (getString == null)
                throw new UnsupportedOperationException("glGetString unavailable");
            var version = (MemorySegment) getString.invokeExact(0x1f02);
            if (version.address() == 0 || !version.reinterpret(512).getString(0).matches("(3\\.[3-9]|[4-9]\\.[0-9]).*"))
                throw new UnsupportedOperationException("OpenGL 3.3 required");
            destroyContext();

            var attributes = arena.allocateFrom(JAVA_INT, GLX_CONTEXT_MAJOR_VERSION_ARB, 3,
                    GLX_CONTEXT_MINOR_VERSION_ARB, 3, GLX_CONTEXT_PROFILE_MASK_ARB, 1, 0);
            context = (MemorySegment) create.invokeExact(display, config, NULL, 1, attributes);
            bind(pbuffer);
        } catch (Throwable failure) {
            close();
            if (failure instanceof Error error)
                throw error;
            throw new UnsupportedOperationException("GLX initialization failed", failure);
        }
    }

    private MemorySegment selectConfig(Arena arena, int screen) {
        var visual = x.p("XDefaultVisual", display, screen);
        var id = (int) x.l("XVisualIDFromVisual", visual);
        var count = arena.allocate(JAVA_INT);
        var attributes = arena.allocateFrom(JAVA_INT, GLX_DRAWABLE_TYPE, 5, GLX_RENDER_TYPE, 1,
                5, 1, 8, 8, 9, 8, 10, 8, 0);
        var list = glx.p("glXChooseFBConfig", display, screen, attributes, count);
        if (list.address() != 0) {
            try {
                int size = count.get(JAVA_INT, 0);
                var configs = list.reinterpret(ADDRESS.byteSize() * size);
                var value = arena.allocate(JAVA_INT);
                for (int i = 0; i < size; i++) {
                    var config = configs.getAtIndex(ADDRESS, i);
                    if (glx.i("glXGetFBConfigAttrib", display, config, GLX_VISUAL_ID, value) == 0
                            && value.get(JAVA_INT, 0) == id)
                        return config;
                }
            } finally {
                x.i("XFree", list);
            }
        }
        throw new UnsupportedOperationException("No GLX framebuffer for the default X11 visual");
    }

    private MethodHandle extension(String name, String signature) {
        var address = procAddress(name);
        return address.address() == 0 ? null
                : Linker.nativeLinker().downcallHandle(address, XDGCall.descriptor(signature));
    }

    @Override
    public MemorySegment procAddress(String name) {
        try (var arena = Arena.ofConfined()) {
            return glx.p("glXGetProcAddressARB", arena.allocateFrom(name));
        }
    }

    @Override
    public boolean isGLES() {
        return false;
    }

    @Override
    public String platformName() {
        return "GLX";
    }

    @Override
    public void makeDeviceContextCurrent() {
        bind(pbuffer);
    }

    private void bind(long drawable) {
        if (closed || context.address() == 0)
            throw new IllegalStateException("No GLX context");
        if (current == drawable)
            return;
        if (glx.i("glXMakeContextCurrent", display, drawable, drawable, context) == 0)
            throw new IllegalStateException("glXMakeContextCurrent failed");
        current = drawable;
    }

    @Override
    public NativeSurface createSurface(NativeHandleCapability handles, int width, int height) {
        long window = handles.nativeHandle();
        if (handles.nativeSurfaceKind() != NativeSurfaceKind.XCB_WINDOW || window == 0)
            throw new IllegalArgumentException("Missing X11 window");
        return new NativeSurface() {
            private int last = -1;
            private boolean released;

            @Override
            public void makeCurrent() {
                if (released)
                    throw new IllegalStateException("GLX drawable is closed");
                bind(window);
            }

            @Override
            public void resize(int width, int height) {}

            @Override
            public void swapBuffers(boolean vsync) {
                int requested = vsync ? 1 : 0;
                if (interval != null && last != requested) {
                    try {
                        interval.invokeExact(display, window, requested);
                    } catch (Throwable failure) {
                        throw new IllegalStateException("glXSwapIntervalEXT failed", failure);
                    }
                    last = requested;
                }
                glx.v("glXSwapBuffers", display, window);
            }

            @Override
            public void close() {
                if (released)
                    return;
                released = true;
                if (!closed && current == window)
                    makeDeviceContextCurrent();
            }
        };
    }

    private void destroyContext() {
        if (current != 0)
            glx.i("glXMakeContextCurrent", display, 0L, 0L, NULL);
        current = 0;
        if (context.address() != 0)
            glx.v("glXDestroyContext", display, context);
        context = NULL;
    }

    @Override
    public void close() {
        if (closed)
            return;
        closed = true;
        destroyContext();
        if (pbuffer != 0)
            glx.v("glXDestroyPbuffer", display, pbuffer);
        x.i("XCloseDisplay", display);
    }
}
