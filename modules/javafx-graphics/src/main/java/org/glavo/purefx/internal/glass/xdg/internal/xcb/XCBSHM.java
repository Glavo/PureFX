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

package org.glavo.purefx.internal.glass.xdg.internal.xcb;

import org.glavo.purefx.internal.ffi.UnixABI;
import org.glavo.purefx.internal.glass.base.geometry.IntDamageRegion;
import org.glavo.purefx.internal.glass.xdg.internal.XDGCall;
import org.glavo.purefx.internal.glass.xdg.internal.XDGSurface;
import org.glavo.purefx.spi.UnixABIProvider.SystemV;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Map;

import static java.lang.foreign.MemorySegment.NULL;

/// Checked requests fence each batch before the next write to shared memory.
@SuppressWarnings("restricted")
final class XCBSHM implements AutoCloseable {
    private final XCBAPI api;
    private final XDGCall extension;
    private final XDGCall libc;
    private final SystemV ipc;
    private MemorySegment pixels = NULL;
    private int segment;

    static XCBSHM open(XCBAPI api) {
        var ipc = UnixABI.current().systemV();
        if (ipc.isEmpty())
            return null;
        try {
            var extension = XDGCall.loadAny(api.arena, List.of("libxcb-shm.so.0", "libxcb-shm.so"), Map.of(
                    "xcb_shm_attach_checked", "ipiib", "xcb_shm_detach", "ipi",
                    "xcb_shm_put_image_checked", "ipiissssssssbbbii"));
            var key = extension.find("xcb_shm_id");
            if (key == null || !api.x.hasFunctions("xcb_get_extension_data", "xcb_request_check")
                    || !extension.hasFunctions("xcb_shm_attach_checked", "xcb_shm_detach", "xcb_shm_put_image_checked"))
                return null;
            var info = api.x.p("xcb_get_extension_data", api.connection, key);
            if (info.equals(NULL) || XCBAPI.u8(info.reinterpret(32), 8) == 0)
                return null;
            var libc = XDGCall.libc(Map.of("shmget", "iili", "shmat", "pipi", "shmdt", "ip", "shmctl", "iiip"));
            if (!libc.hasFunctions("shmget", "shmat", "shmdt", "shmctl"))
                return null;
            return new XCBSHM(api, extension, libc, ipc.get());
        } catch (IllegalArgumentException | LinkageError unavailable) {
            return null;
        }
    }

    private XCBSHM(XCBAPI api, XDGCall extension, XDGCall libc, SystemV ipc) {
        this.api = api;
        this.extension = extension;
        this.libc = libc;
        this.ipc = ipc;
    }

    private boolean checked(int cookie) {
        var error = api.x.p("xcb_request_check", api.connection, cookie);
        if (error.equals(NULL))
            return true;
        api.free(error);
        return false;
    }

    private boolean attach(long size) {
        close();
        int id = libc.i("shmget", ipc.privateKey(), size, 0600 | ipc.create());
        if (id < 0)
            return false;
        try {
            var address = libc.p("shmat", id, NULL, 0);
            if (address.address() == -1)
                return false;
            try {
                if (address.equals(NULL))
                    return false;
                int xid = api.id();
                if (!checked(extension.i("xcb_shm_attach_checked", api.connection, xid, id, 1)))
                    return false;
                pixels = address.reinterpret(size);
                segment = xid;
                return true;
            } finally {
                if (pixels.equals(NULL))
                    libc.i("shmdt", address);
            }
        } finally {
            libc.i("shmctl", id, ipc.remove(), NULL);
        }
    }

    boolean put(int window, int gc, MemorySegment source, int width, int height, int depth, IntDamageRegion damage) {
        if (width > 32767 || height > 32767)
            return false;
        long size = 4L * width * height;
        if (pixels.byteSize() < size && !attach(size))
            return false;
        XDGSurface.copyPixels(source, pixels, width, damage, api.format.order());
        for (var r : damage.rects()) {
            if (!checked(extension.i("xcb_shm_put_image_checked", api.connection, window, gc, width, height,
                    r.x(), r.y(), r.width(), r.height(), r.x(), r.y(), depth, 2, 0, segment, 0)))
                return false;
        }
        return true;
    }

    @Override
    public void close() {
        if (pixels.equals(NULL))
            return;
        try {
            extension.i("xcb_shm_detach", api.connection, segment);
        } finally {
            libc.i("shmdt", pixels);
            pixels = NULL;
        }
    }
}
