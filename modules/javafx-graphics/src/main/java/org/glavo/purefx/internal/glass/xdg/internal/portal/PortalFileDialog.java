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

package org.glavo.purefx.internal.glass.xdg.internal.portal;

import org.glavo.purefx.internal.glass.xdg.internal.XDGURIList;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusConnection;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusMessage;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue;
import org.glavo.purefx.internal.glass.spi.dialog.FileDialogCapability;
import org.glavo.purefx.internal.glass.spi.dialog.FileDialogMode;
import org.glavo.purefx.internal.glass.spi.dialog.FileDialogRequest;
import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;
import org.glavo.purefx.internal.glass.spi.surface.WindowSurface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue.*;

/// Asynchronous portal requests scoped to one session connection.
@NotNullByDefault
public final class PortalFileDialog implements FileDialogCapability {
    /// Portal destination.
    static final String SERVICE = PortalRequests.SERVICE;

    /// Portal entry point.
    static final String DESKTOP = PortalRequests.DESKTOP;

    /// Pending requests.
    private final PortalRequests requests;

    /// Uses the session bus when available.
    public PortalFileDialog(@Nullable DBusConnection bus) {
        requests = new PortalRequests(bus);
    }

    /// Accepts results only from the service that returned the request handle.
    @Override
    public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(
            @Nullable WindowSurface owner, FileDialogRequest request) {
        String parent = parentWindow(owner);
        String method = request.mode() == FileDialogMode.SAVE_FILE ? "SaveFile" : "OpenFile";
        return requests.invoke("org.freedesktop.portal.FileChooser", method,
                token -> new DBusValue[] { s(parent), s(request.title()), options(request, token) })
                .thenApply(signal -> signal == null ? List.<Path>of() : paths(signal))
                .exceptionally(_ -> List.of());
    }

    /// X11 parents use hexadecimal XIDs. Wayland needs an exported foreign handle.
    private static String parentWindow(@Nullable WindowSurface owner) {
        if (owner == null)
            return "";
        @Nullable
        NativeHandleCapability nativeWindow = owner.queryCapability(NativeHandleCapability.class);
        return nativeWindow != null && nativeWindow.nativeSurfaceKind() == NativeSurfaceKind.XCB_WINDOW
                ? "x11:" + Long.toHexString(nativeWindow.nativeHandle())
                : "";
    }

    /// Encodes mode flags, NUL-terminated folder bytes and named glob groups.
    private static DBusValue options(FileDialogRequest request, String token) {
        var options = new ArrayList<DBusValue>();
        options.add(entry(s("handle_token"), v(s(token))));
        switch (request.mode()) {
            case OPEN_MULTIPLE -> options.add(entry(s("multiple"), v(b(true))));
            case SELECT_DIRECTORY -> options.add(entry(s("directory"), v(b(true))));
            case SAVE_FILE -> {
                if (request.defaultFileName() != null) {
                    options.add(entry(s("current_name"), v(s(request.defaultFileName()))));
                }
            }
            case OPEN_FILE -> {
            }
        }
        if (request.initialDirectory() != null) {
            var bytes = new ArrayList<DBusValue>();
            String folder = request.initialDirectory().toAbsolutePath().toString();
            for (byte value : folder.getBytes(StandardCharsets.UTF_8))
                bytes.add(y(value & 255));
            bytes.add(y(0));
            options.add(entry(s("current_folder"), v(array("y", bytes))));
        }
        if (!request.filters().isEmpty()) {
            var filters = new ArrayList<DBusValue>();
            for (var filter : request.filters()) {
                var patterns = new ArrayList<DBusValue>();
                for (String extension : filter.extensions())
                    patterns.add(struct(u(0), s("*." + extension)));
                filters.add(struct(s(filter.description()), array("(us)", patterns)));
            }
            options.add(entry(s("filters"), v(array("(sa(us))", filters))));
        }
        return array("{sv}", options);
    }

    /// A cancelled or malformed response never selects a file.
    private static @Unmodifiable List<Path> paths(DBusMessage signal) {
        var body = signal.body();
        if (body.size() != 2 || body.getFirst().number().intValue() != 0)
            return List.of();
        for (var option : body.get(1).items()) {
            if (!"uris".equals(option.items().getFirst().text()))
                continue;
            var uris = option.items().getLast().unwrap().items();
            var paths = new ArrayList<Path>();
            for (var uri : uris) {
                if (uri.text().lines().count() == 1)
                    paths.addAll(XDGURIList.parse(uri.text()));
            }
            return List.copyOf(paths);
        }
        return List.of();
    }
}
