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

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.host.DesktopLaunchCapability;
import java.lang.foreign.Arena;
import java.net.URI;
import java.nio.file.*;
import java.util.concurrent.CompletableFuture;
import static java.lang.foreign.MemorySegment.NULL;
import static java.nio.charset.StandardCharsets.UTF_16LE;
import static org.glavo.purefx.internal.glass.win32.internal.Call.*;

/// Asynchronous shell verbs with no command-line parsing.
@NotNullByDefault
public final class Win32DesktopLaunch implements DesktopLaunchCapability {
    /// Stateless service.
    public Win32DesktopLaunch() {}

    /// Validates before dispatching.
    @Override
    public CompletableFuture<Boolean> openURI(URI uri) {
        return launch(DesktopLaunchCapability.validateExternalURI(uri).toASCIIString(), false);
    }

    /// Opens an existing filesystem item.
    @Override
    public CompletableFuture<Boolean> openPath(Path path) {
        return local(path, false);
    }

    /// Selects a shell item by PIDL.
    @Override
    public CompletableFuture<Boolean> revealInFileManager(Path path) {
        return local(path, true);
    }

    /// Avoid invoking handlers for missing items.
    private static CompletableFuture<Boolean> local(Path path, boolean reveal) {
        var item = DesktopLaunchCapability.validateLocalPath(path);
        return Files.exists(item) ? launch(item.toString(), reveal) : CompletableFuture.completedFuture(false);
    }

    /// A dedicated OS thread keeps the COM apartment stable across shell extension calls.
    private static CompletableFuture<Boolean> launch(String target, boolean reveal) {
        return CompletableFuture.supplyAsync(() -> {
            if (CoInitializeEx.number(NULL, 2) < 0)
                return false;
            try (var arena = Arena.ofConfined()) {
                var item = arena.allocateFrom(target, UTF_16LE);
                if (!reveal)
                    return ShellExecuteW.pointer(NULL, arena.allocateFrom("open", UTF_16LE),
                            item, NULL, NULL, 1).address() > 32;
                if (!ILCreateFromPathW.available() || !ILFree.available() || !SHOpenFolderAndSelectItems.available())
                    return false;
                var id = ILCreateFromPathW.pointer(item);
                if (id.address() == 0)
                    return false;
                try {
                    return SHOpenFolderAndSelectItems.number(id, 0, NULL, 0) >= 0;
                } finally {
                    ILFree.invoke(id);
                }
            } finally {
                CoUninitialize.invoke();
            }
        }, task -> Thread.ofPlatform().daemon().name("PureFX-Shell").start(task));
    }
}
