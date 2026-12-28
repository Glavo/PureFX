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

package org.glavo.purefx.internal.glass.win32.internal;

import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.surface.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.purefx.internal.glass.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.*;

/// Client-area pointer shape and shell file-drop registration for one HWND.
@NotNullByDefault
public final class WindowDesktop implements CursorCapability, DropTargetCapability {
    /// Owning client window.
    private final Win32Surface window;

    /// Borrowed shared cursors, never destroyed by the client.
    private final EnumMap<CursorShape, MemorySegment> cursors = new EnumMap<>(CursorShape.class);

    /// Desired client shape.
    private CursorShape current = CursorShape.DEFAULT;
    private MemorySegment custom = NULL;

    /// Null disables WM_DROPFILES.
    private @Nullable DropTargetHandler handler;

    private @Nullable OLETransfer target;

    /// Defers native operations until attachment.
    WindowDesktop(Win32Surface window) {
        this.window = window;
    }

    /// Maps portable shapes to shared system resources.
    private static MemorySegment load(CursorShape shape) {
        int id = switch (shape) {
            case DEFAULT -> 32512;
            case POINTER, GRAB -> 32649;
            case TEXT -> 32513;
            case CROSSHAIR -> 32515;
            case MOVE, GRABBING -> 32646;
            case NOT_ALLOWED -> 32648;
            case WAIT -> 32514;
            case PROGRESS -> 32650;
            case RESIZE_EW -> 32644;
            case RESIZE_NS -> 32645;
            case RESIZE_NESW -> 32643;
            case RESIZE_NWSE -> 32642;
            case NONE -> 0;
        };
        return id == 0 ? NULL : LoadCursorW.handle(NULL, MemorySegment.ofAddress(id));
    }

    /// Applies the client cursor immediately only while this window owns the pointer.
    @Override
    public void setCursor(CursorShape shape) {
        window.requireLive();
        current = java.util.Objects.requireNonNull(shape);
        replaceCursor(NULL);
        updateCursor();
    }

    @Override
    public void setCursor(org.glavo.purefx.internal.glass.spi.tray.TrayIconImage image, int x, int y) {
        window.requireLive();
        replaceCursor(Win32WindowSurface.createIcon(image, false, x, y));
        updateCursor();
    }

    private void replaceCursor(MemorySegment value) {
        var old = custom;
        custom = value;
        if (old.address() != 0) {
            if (GetCursor.pointer().address() == old.address())
                SetCursor.invoke(value);
            DestroyIcon.number(old);
        }
    }

    void close() {
        detach();
        replaceCursor(NULL);
    }

    private void updateCursor() {
        try (var arena = Arena.ofConfined()) {
            var point = arena.allocate(Win32ABI.POINT_LAYOUT);
            if (GetCursorPos.exactInt(point) == 0)
                return;
            long capture = GetCapture.pointer().address();
            if (capture != window.hwnd.address()
                    && WindowFromPoint.pointer(point).address() != window.hwnd.address())
                return;
            if (capture == window.hwnd.address()) {
                setCursorMessage(1);
                return;
            }
            long packed = (point.get(JAVA_INT, 0) & 0xffff) | ((long) point.get(JAVA_INT, 4) << 16);
            setCursorMessage(SendMessageW.result(window.hwnd, 0x84, 0L, packed));
        }
    }

    /// Non-client hit codes always delegate to DefWindowProcW.
    public long setCursorMessage(long lParam) {
        if ((lParam & 0xffff) != 1)
            return Long.MIN_VALUE;
        SetCursor.invoke(custom.address() != 0 ? custom : cursors.computeIfAbsent(current, WindowDesktop::load));
        return 1;
    }

    /// Whether this window has retained software frame storage.
    public boolean hasStorage() {
        return window.queryCapability(SoftwarePresentCapability.class) instanceof DIBPresenter dib && dib.hasStorage();
    }

    /// Enables shell delivery only while a drop target is registered.
    @Override
    public void setDropHandler(@Nullable DropTargetHandler handler) {
        window.requireLive();
        if (this.handler != null)
            detach();
        this.handler = handler;
        if (handler == null)
            return;
        if (window.loop.ole())
            target = OLETransfer.register(window, handler);
        if (target == null)
            DragAcceptFiles.invoke(window.hwnd, 1);
    }

    /// Releases the handler before window destruction.
    void detach() {
        if (target != null) {
            target.revoke();
            target = null;
        } else if (handler != null)
            DragAcceptFiles.invoke(window.hwnd, 0);
        handler = null;
    }

    /// Preserves native path text alongside CRLF-delimited escaped file URIs.
    public static DataTransfer files(List<Path> paths) {
        String text = paths.stream().map(Path::toString).collect(Collectors.joining("\n"));
        String uris = paths.stream().map(path -> path.toUri().toASCIIString()).collect(Collectors.joining("\r\n"));
        return DataTransfer.builder().putText(text).putBytes(DataTransfer.TEXT_URI_LIST, uris.getBytes(UTF_8)).build();
    }

    /// CF_HDROP uses an absolute file list terminated by a second wide NUL.
    static byte @Nullable [] dropFiles(DataTransfer data) {
        byte[] list = data.getBytes(DataTransfer.TEXT_URI_LIST);
        if (list == null)
            return null;
        var paths = new StringBuilder();
        for (String uri : new String(list, UTF_8).lines().toList()) {
            if (!uri.startsWith("file:"))
                continue;
            try {
                paths.append(Path.of(java.net.URI.create(uri))).append('\0');
            } catch (IllegalArgumentException ignored) {
                // Non-local URIs remain available in text/uri-list.
            }
        }
        if (paths.isEmpty())
            return null;
        byte[] names = paths.append('\0').toString().getBytes(UTF_16LE);
        var output = java.nio.ByteBuffer.allocate(Math.addExact(20, names.length))
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        output.putInt(0, 20).putInt(16, 1).position(20).put(names);
        return output.array();
    }

    static byte @Nullable [] readFiles(MemorySegment handle) {
        try (var arena = Arena.ofConfined()) {
            return files(paths(handle, arena)).getBytes(DataTransfer.TEXT_URI_LIST);
        }
    }

    private static List<Path> paths(MemorySegment handle, Arena arena) {
        int count = DragQueryFileW.number(handle, -1, NULL, 0);
        var paths = new ArrayList<Path>();
        for (int index = 0; index < count; index++) {
            int size = DragQueryFileW.number(handle, index, NULL, 0) + 1;
            var name = arena.allocate(size * 2L, 2);
            if (DragQueryFileW.number(handle, index, name, size) > 0)
                paths.add(Path.of(name.getString(0, UTF_16LE)));
        }
        return paths;
    }

    /// Copies shell paths before returning ownership of HDROP.
    void drop(MemorySegment handle, int modifiers) {
        try (var arena = Arena.ofConfined()) {
            if (handler == null)
                return;
            var point = arena.allocate(8, 4);
            DragQueryPoint.number(handle, point);
            float scale = window.metrics().scaleFactor();
            handler.onDropEvent(new HostDropEvent(DropAction.DROP, point.get(JAVA_INT, 0) / scale,
                    point.get(JAVA_INT, 4) / scale, files(paths(handle, arena)), modifiers));
        } finally {
            DragFinish.invoke(handle);
        }
    }
}
