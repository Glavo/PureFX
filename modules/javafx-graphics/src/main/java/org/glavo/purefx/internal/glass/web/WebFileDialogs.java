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

package org.glavo.purefx.internal.glass.web;

import org.glavo.purefx.internal.glass.spi.clipboard.DataTransfer;
import org.glavo.purefx.internal.glass.spi.dialog.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.web.net.WebSocketPeer;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static java.nio.file.StandardWatchEventKinds.*;

/// Files sent by a browser live only in private, per-transfer directories.
final class WebFileDialogs implements FileDialogCapability, AutoCloseable {
    private static final int MAX_FILES = 256;
    private static final long MAX_BYTES = 256L << 20;
    private final WebPlatformHost host;
    private final List<Path> temporary = new ArrayList<>();
    private final Set<WatchService> watches = new HashSet<>();
    private int next;
    private Transfer current;

    WebFileDialogs(WebPlatformHost host) {
        this.host = host;
    }

    private static final class Transfer {
        final int id;
        final FileDialogMode mode;
        final CompletableFuture<List<Path>> result = new CompletableFuture<>();
        final List<Path> paths = new ArrayList<>();
        Path folder;
        OutputStream out;
        long size;

        Transfer(int id, FileDialogMode mode) {
            this.id = id;
            this.mode = mode;
        }

        void finishFile() throws IOException {
            if (out != null) {
                out.close();
                out = null;
            }
        }
    }

    @Override
    public synchronized CompletableFuture<List<Path>> showFileDialog(WindowSurface owner, FileDialogRequest request) {
        if (!host.sessions.online() || current != null)
            return CompletableFuture.completedFuture(List.of());
        var transfer = current = new Transfer(++next, request.mode());
        host.sessions.control(Map.of("type", "files", "request", transfer.id, "mode", request.mode().name(),
                "title", request.title(), "name", Objects.requireNonNullElse(request.defaultFileName(), ""),
                "extensions", request.filters().stream().flatMap(f -> f.extensions().stream()).distinct().toList()));
        return transfer.result;
    }

    synchronized void drop(WebWindowSurface window, float x, float y, int mods) {
        if (current != null || window.drop == null)
            return;
        var transfer = current = new Transfer(++next, FileDialogMode.OPEN_MULTIPLE);
        transfer.result.thenAccept(paths -> host.eventLoop().post(() -> {
            if (paths.isEmpty() || !window.acceptsInput() || window.drop == null)
                return;
            var uris = String.join("\r\n", paths.stream().map(path -> path.toUri().toASCIIString()).toList());
            var data = DataTransfer.builder().putBytes(DataTransfer.TEXT_URI_LIST,
                    uris.getBytes(StandardCharsets.UTF_8)).build();
            for (var action : List.of(DropAction.ENTER, DropAction.OVER, DropAction.DROP)) {
                if (window.drop != null)
                    window.drop.onDropEvent(new HostDropEvent(action, x, y, data, mods));
            }
        }));
        host.sessions.control(Map.of("type", "files", "request", transfer.id, "mode", "DROP"));
    }

    private static String fileName(String value) throws IOException {
        if (value.isBlank() || value.equals(".") || value.equals("..") || value.length() > 240
                || value.indexOf('/') >= 0 || value.indexOf('\\') >= 0 || value.indexOf(':') >= 0
                || value.indexOf(0) >= 0)
            throw new IOException("Invalid browser filename");
        return value;
    }

    /// F, request ID, operation (0 cancel, 1 start, 2 data, 3 finish, 4 save), payload.
    synchronized void receive(WebSocketPeer peer, byte[] bytes) {
        if (bytes.length < 6 || current == null || !host.sessions.controls(peer))
            return;
        var in = ByteBuffer.wrap(bytes);
        var transfer = current;
        if (in.getInt(1) != transfer.id)
            return;
        try {
            int op = bytes[5];
            if (op == 0) {
                cancel();
                return;
            }
            if (transfer.folder == null) {
                transfer.folder = Files.createTempDirectory("purefx-web-");
                temporary.add(transfer.folder);
            }
            if (transfer.mode == FileDialogMode.SAVE_FILE) {
                if (op != 4) throw new IOException("Expected a filename");
                String name = fileName(new String(bytes, 6, bytes.length - 6, StandardCharsets.UTF_8));
                Path file = transfer.folder.resolve(name);
                var watcher = FileSystems.getDefault().newWatchService();
                transfer.folder.register(watcher, ENTRY_CREATE, ENTRY_MODIFY);
                watches.add(watcher);
                temporary.add(file);
                Thread.startVirtualThread(() -> download(watcher, peer, file, transfer.id));
                current = null;
                transfer.result.complete(List.of(file));
                return;
            }
            switch (op) {
                case 1 -> {
                    transfer.finishFile();
                    if (transfer.paths.size() >= MAX_FILES
                            || transfer.mode == FileDialogMode.OPEN_FILE && !transfer.paths.isEmpty())
                        throw new IOException("Too many files");
                    String name = fileName(new String(bytes, 6, bytes.length - 6, StandardCharsets.UTF_8));
                    Path file = transfer.folder.resolve(name);
                    transfer.out = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW);
                    transfer.paths.add(file);
                    temporary.add(file);
                }
                case 2 -> {
                    transfer.size += bytes.length - 6;
                    if (transfer.out == null || transfer.size > MAX_BYTES)
                        throw new IOException("Invalid upload or size limit exceeded");
                    transfer.out.write(bytes, 6, bytes.length - 6);
                }
                case 3 -> {
                    transfer.finishFile();
                    current = null;
                    transfer.result.complete(transfer.mode == FileDialogMode.SELECT_DIRECTORY
                            ? List.of(transfer.folder) : List.copyOf(transfer.paths));
                }
                default -> throw new IOException("Invalid file transfer");
            }
        } catch (IOException | InvalidPathException failure) {
            cancel();
            System.getLogger("org.glavo.purefx.web").log(System.Logger.Level.WARNING, "Upload failed", failure);
        }
    }

    private void download(WatchService watcher, WebSocketPeer peer, Path file, int id) {
        try (watcher) {
            WatchKey key = watcher.take();
            do {
                key.pollEvents();
                if (!key.reset()) return;
                key = watcher.poll(750, TimeUnit.MILLISECONDS);
            } while (key != null);
            if (!host.sessions.controls(peer) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(file) > MAX_BYTES)
                return;
            try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                byte[] chunk = new byte[65536];
                for (int count; (count = stream.read(chunk)) >= 0;) {
                    if (!peer.sendBinary(ByteBuffer.allocate(count + 5).put((byte) 'D').putInt(id)
                            .put(chunk, 0, count).array()))
                        return;
                }
                peer.sendBinary(ByteBuffer.allocate(5).put((byte) 'D').putInt(id).array());
            }
        } catch (ClosedWatchServiceException ignored) {
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException failure) {
            System.getLogger("org.glavo.purefx.web").log(System.Logger.Level.WARNING, "Download failed", failure);
        } finally {
            synchronized (this) {
                watches.remove(watcher);
            }
        }
    }

    synchronized void cancel() {
        if (current == null)
            return;
        var transfer = current;
        current = null;
        try {
            transfer.finishFile();
        } catch (IOException ignored) {}
        transfer.result.complete(List.of());
    }

    @Override
    public synchronized void close() {
        cancel();
        for (var watcher : watches) {
            try {
                watcher.close();
            } catch (IOException ignored) {}
        }
        for (Path path : temporary.reversed()) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {}
        }
    }
}
