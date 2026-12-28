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

package org.glavo.purefx.internal.glass;

import com.sun.glass.ui.Application;
import com.sun.glass.ui.Pixels;
import com.sun.glass.ui.SystemClipboard;
import org.glavo.purefx.internal.glass.spi.clipboard.*;
import org.glavo.purefx.internal.glass.win32.Win32PlatformHost;
import org.glavo.purefx.internal.glass.macos.MacOSPlatformHost;
import org.glavo.purefx.internal.glass.xdg.XDGPlatformHost;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;

import static java.nio.charset.StandardCharsets.UTF_8;

final class DesktopClipboard extends SystemClipboard {
    private final DesktopApplication app = DesktopApplication.current();
    private final boolean drag;
    private final ClipboardCapability clipboard;
    private DataTransfer local;

    DesktopClipboard(String name) {
        super(name);
        drag = DND.equals(name);
        clipboard = SYSTEM.equals(name) ? app.host().queryCapability(ClipboardCapability.class) : null;
        if (clipboard != null)
            clipboard.setChangeListener(this::contentChanged);
    }

    @Override
    protected boolean isOwner() {
        return clipboard == null && (!drag || app.dropData == null);
    }

    @Override
    protected int supportedSourceActionsFromSystem() {
        return ACTION_ANY;
    }

    @Override
    protected void pushTargetActionToSystem(int action) {
        actionPerformed(action);
    }

    static byte[] straightPixels(Pixels pixels, boolean rgba) {
        var data = pixels.getPixels();
        var src = data instanceof IntBuffer ints ? ints
                : ((ByteBuffer) data).duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        byte[] result = new byte[pixels.getWidth() * pixels.getHeight() * 4];
        for (int i = 0; i < result.length; i += 4) {
            int pixel = src.get(i / 4);
            int alpha = pixel >>> 24;
            if (alpha == 0)
                continue;
            result[i + 3] = (byte) alpha;
            for (int j = 0; j < 3; j++) {
                int component = pixel >>> (j * 8) & 255;
                result[i + (rgba ? 2 - j : j)] = (byte) Math.min(255, (component * 255 + alpha / 2) / alpha);
            }
        }
        return result;
    }

    @Override
    protected void pushToSystem(HashMap<String, Object> data, int actions) {
        var builder = DataTransfer.builder();
        for (String type : data.keySet()) {
            Object value = getLocalData(type);
            if (value instanceof String str)
                builder.putBytes(type, str.getBytes(UTF_8));
            else if (value instanceof String[] files && FILE_LIST_TYPE.equals(type)) {
                var list = new StringBuilder();
                for (String file : files)
                    list.append(Path.of(file).toUri().toASCIIString()).append("\r\n");
                builder.putBytes(URI_TYPE, list.toString().getBytes(UTF_8));
            } else if (value instanceof Pixels image) {
                builder.putBytes(DataTransfer.IMAGE_PNG,
                        GlassPNG.encode(image.getWidth(), image.getHeight(), straightPixels(image, false)));
            } else if (value instanceof ByteBuffer buffer && !type.equals(DRAG_IMAGE)
                    && !type.equals(DRAG_IMAGE_OFFSET)) {
                byte[] bytes = new byte[buffer.remaining()];
                buffer.duplicate().get(bytes);
                builder.putBytes(type, bytes);
            }
        }
        local = builder.build();
        if (clipboard != null)
            clipboard.write(local);
        if (drag) {
            int mask = actions & 3 | ((actions & ACTION_REFERENCE) != 0 ? 4 : 0);
            int effect = switch (app.host()) {
                case Win32PlatformHost win -> win.startDrag(local, mask);
                case MacOSPlatformHost mac -> mac.startDrag(local, mask);
                case XDGPlatformHost xdg -> xdg.startDrag(local, mask);
                default -> 0;
            };
            actionPerformed(effect == 4 ? ACTION_REFERENCE : effect);
        }
    }

    private DataTransfer read() {
        var snapshot = drag ? app.dropData : clipboard == null ? local : app.await(clipboard.readAsync());
        return snapshot == null ? DataTransfer.empty() : snapshot;
    }

    private static String[] files(DataTransfer data) {
        byte[] list = data.getBytes(URI_TYPE);
        if (list == null)
            return new String[0];
        return new String(list, UTF_8).lines().filter(line -> line.startsWith("file:")).map(line -> {
            try {
                return Path.of(URI.create(line)).toString();
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }).filter(java.util.Objects::nonNull).toArray(String[]::new);
    }

    @Override
    protected Object popFromSystem(String mime) {
        var snapshot = read();
        if (FILE_LIST_TYPE.equals(mime))
            return files(snapshot);
        if (RAW_IMAGE_TYPE.equals(mime)) {
            byte[] bytes = snapshot.getBytes(DataTransfer.IMAGE_PNG);
            if (bytes == null)
                return null;
            var image = GlassPNG.decode(bytes);
            byte[] data = image.bgra();
            for (int i = 0; i < data.length; i += 4) {
                int alpha = data[i + 3] & 255;
                for (int j = 0; j < 3; j++)
                    data[i + j] = (byte) (((data[i + j] & 255) * alpha + 127) / 255);
            }
            return Application.GetApplication().createPixels(image.width(), image.height(), ByteBuffer.wrap(data));
        }
        byte[] bytes = snapshot.getBytes(mime);
        if (bytes == null)
            return null;
        return mime.startsWith("text/") ? new String(bytes, UTF_8) : ByteBuffer.wrap(bytes);
    }

    @Override
    protected String[] mimesFromSystem() {
        var snapshot = read();
        var types = new HashSet<>(snapshot.mimeTypes());
        if (snapshot.hasMIME(DataTransfer.IMAGE_PNG))
            types.add(RAW_IMAGE_TYPE);
        if (files(snapshot).length > 0 || drag && snapshot.hasMIME(URI_TYPE))
            types.add(FILE_LIST_TYPE);
        return types.toArray(String[]::new);
    }

    @Override
    protected void close() {
        if (clipboard != null)
            clipboard.setChangeListener(null);
        super.close();
    }
}
