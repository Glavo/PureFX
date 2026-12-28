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

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.xdg.internal.dbus.*;
import org.glavo.purefx.internal.glass.spi.host.DesktopLaunchCapability;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.glavo.purefx.internal.glass.xdg.internal.dbus.DBusValue.*;

/// Portal and file manager actions, falling back to a direct executable without a shell.
@NotNullByDefault
public final class PortalDesktopLaunch implements DesktopLaunchCapability {
    /// Session bus, absent on minimal window managers.
    private final @Nullable DBusConnection bus;

    /// Shared portal response correlator.
    private final PortalRequests requests;

    /// Uses the host session bus.
    public PortalDesktopLaunch(@Nullable DBusConnection bus) {
        this.bus = bus;
        requests = new PortalRequests(bus);
    }

    /// Requests a safe external URI.
    @Override
    public CompletableFuture<Boolean> openURI(URI uri) {
        return open(DesktopLaunchCapability.validateExternalURI(uri).toASCIIString());
    }

    /// Converts a validated path to an escaped file URI and invokes xdg-open directly because OpenURI rejects file:.
    @Override
    public CompletableFuture<Boolean> openPath(Path path) {
        var item = DesktopLaunchCapability.validateLocalPath(path);
        return Files.exists(item) ? fallback(item.toUri().toASCIIString()) : CompletableFuture.completedFuture(false);
    }

    /// Requests selection, falling back to opening the containing directory.
    @Override
    public CompletableFuture<Boolean> revealInFileManager(Path path) {
        var item = DesktopLaunchCapability.validateLocalPath(path);
        if (!Files.exists(item))
            return CompletableFuture.completedFuture(false);
        var folder = item.getParent() == null ? item : item.getParent();
        if (bus == null)
            return openPath(folder);
        return bus.call("org.freedesktop.FileManager1", "/org/freedesktop/FileManager1", "org.freedesktop.FileManager1",
                "ShowItems", array("s", List.of(s(item.toUri().toASCIIString()))), s(""))
                .handle((reply, error) -> error == null && reply.type() == 2)
                .thenCompose(ok -> ok ? CompletableFuture.completedFuture(true) : openPath(folder));
    }

    /// Never override a portal cancellation with a second launch.
    private CompletableFuture<Boolean> open(String uri) {
        if (bus == null || bus.disconnected().isDone())
            return fallback(uri);
        return requests.invoke("org.freedesktop.portal.OpenURI", "OpenURI", token -> new DBusValue[] {
            s(""), s(uri), array("{sv}", List.of(entry(s("handle_token"), v(s(token))))) }, true)
                .thenApply(reply -> reply != null && !reply.body().isEmpty()
                        && reply.body().getFirst().number().intValue() == 0)
                .exceptionallyCompose(_ -> fallback(uri));
    }

    /// Waits for xdg-open off the UI thread.
    private static CompletableFuture<Boolean> fallback(String uri) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                var process = new ProcessBuilder("xdg-open", uri).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
                process.getOutputStream().close();
                return process.waitFor() == 0;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            } catch (IOException unavailable) {
                return false;
            }
        }, Thread::startVirtualThread);
    }
}
