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

package org.glavo.purefx.internal.glass.macos;

import org.jetbrains.annotations.*;
import org.glavo.purefx.internal.glass.spi.host.*;
import org.glavo.purefx.internal.glass.spi.surface.*;
import org.glavo.purefx.internal.glass.spi.clipboard.*;
import org.glavo.purefx.internal.glass.spi.dialog.*;
import org.glavo.purefx.internal.glass.macos.internal.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.nio.file.Path;
import static java.lang.foreign.ValueLayout.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.purefx.internal.glass.macos.internal.MacOSObjC.*;

/// Main-thread pasteboard, appearance and asynchronous panel services.
@NotNullByDefault
@SuppressWarnings({ "try", "restricted" })
final class MacOSDesktop
        implements DesktopLaunchCapability, ClipboardCapability, SystemAppearanceCapability, FileDialogCapability {
    /// Main application.
    private final MacOSPlatformHost host;

    /// Last known preference snapshot.
    private SystemAppearance appearance = SystemAppearance.DEFAULT;

    /// Active session observer.
    private @Nullable Consumer<SystemAppearance> listener;

    /// Outstanding native panels, keyed by the captured block identifier.
    private static final Map<Long, RunnableDialog> PENDING = new HashMap<>();

    /// Process-unique block capture.
    private static long nextID;

    /// Keeps the panel alive until completion.
    @NotNullByDefault
    private record RunnableDialog(MacOSDesktop owner, MemorySegment panel, boolean save,
            CompletableFuture<@Unmodifiable List<Path>> result) {}

    /// Block descriptor and invoke pointer remain valid for all copied blocks.
    private static final MemorySegment DESCRIPTOR = Arena.global().allocateFrom(JAVA_LONG, 0, 40);

    /// Exceptions must not escape the Objective-C block.
    private static final MemorySegment INVOKE = stub("vpl", args -> {
        try {
            long id = ((MemorySegment) args[0]).reinterpret(40).get(JAVA_LONG, 32);
            @Nullable
            var dialog = PENDING.remove(id);
            if (dialog != null) {
                try {
                    complete(dialog, (long) args[1] == 1);
                } catch (Throwable error) {
                    dialog.result.completeExceptionally(error);
                    dialog.owner.host.report(error);
                } finally {
                    send(dialog.panel, "release");
                }
            }
        } catch (Throwable ignored) {
            /* Never cross the block ABI. */ }
        return NULL;
    });

    /// Captures the startup appearance.
    MacOSDesktop(MacOSPlatformHost host) {
        this.host = host;
        refresh();
    }

    /// Refreshes on workspace or view appearance notifications.
    void refresh() {
        var workspace = ptr(cls("NSWorkspace"), "sharedWorkspace");
        var name = responds(host.loop.app, "effectiveAppearance")
                ? text(ptr(ptr(host.loop.app, "effectiveAppearance"), "name"))
                : "NSAppearanceNameAqua";
        var next = MacOSAppearanceParser.parse(name,
                responds(workspace, "accessibilityDisplayShouldIncreaseContrast")
                        && flag(workspace, "accessibilityDisplayShouldIncreaseContrast"),
                responds(workspace, "accessibilityDisplayShouldReduceMotion")
                        && flag(workspace, "accessibilityDisplayShouldReduceMotion"),
                accent());
        if (!next.equals(appearance)) {
            appearance = next;
            if (listener != null)
                listener.accept(next);
        }
    }

    private static @Nullable Integer accent() {
        var colors = cls("NSColor");
        if (!responds(colors, "controlAccentColor"))
            return null;
        var rgb = ptr(ptr(colors, "controlAccentColor"), "colorUsingColorSpace:",
                ptr(cls("NSColorSpace"), "sRGBColorSpace"));
        if (rgb.address() == 0)
            return null;
        return MacOSAppearanceParser.argb((double) msg("d", rgb, "redComponent"),
                (double) msg("d", rgb, "greenComponent"), (double) msg("d", rgb, "blueComponent"));
    }

    /// Current system settings.
    @Override
    public SystemAppearance currentAppearance() {
        return appearance;
    }

    /// Replaces the active observer.
    @Override
    public void setListener(@Nullable Consumer<SystemAppearance> value) {
        listener = value;
    }

    /// General system pasteboard.
    private static MemorySegment board() {
        return ptr(cls("NSPasteboard"), "generalPasteboard");
    }

    /// Writes PNG, Unicode and HTML representations.
    @Override
    public void write(DataTransfer data) {
        try (var scope = pool()) {
            var pb = board();
            number(pb, "clearContents");
            var items = pasteboardItems(data);
            if (number(items, "count") > 0)
                msg("bp", pb, "writeObjects:", items);
            checkClipboard();
        }
    }

    static MemorySegment pasteboardItems(DataTransfer data) {
        var items = ptr(cls("NSMutableArray"), "array");
        byte @Nullable [] urls = data.getBytes(DataTransfer.TEXT_URI_LIST);
        if (urls != null) {
            for (var url : new String(urls, java.nio.charset.StandardCharsets.UTF_8).lines().toList()) {
                if (url.isBlank() || url.startsWith("#"))
                    continue;
                var item = ptr(ptr(cls("NSPasteboardItem"), "new"), "autorelease");
                msg("bpp", item, "setString:forType:", str(url),
                        str(url.startsWith("file:") ? "public.file-url" : "public.url"));
                send(items, "addObject:", item);
            }
        }
        var first = ptr(items, "firstObject");
        if (first.address() == 0) {
            first = ptr(ptr(cls("NSPasteboardItem"), "new"), "autorelease");
            send(items, "addObject:", first);
        }
        byte @Nullable [] bytes = data.getBytes(DataTransfer.IMAGE_PNG);
        if (bytes != null && bytes.length > 0)
            try (var arena = Arena.ofConfined()) {
                var png = msg("ppl", cls("NSData"), "dataWithBytes:length:", arena.allocateFrom(JAVA_BYTE, bytes),
                        (long) bytes.length);
                msg("bpp", first, "setData:forType:", png, str("public.png"));
            }
        if (data.getText() != null)
            msg("bpp", first, "setString:forType:", str(data.getText()), str("public.utf8-plain-text"));
        if (data.getHTML() != null)
            msg("bpp", first, "setString:forType:", str(data.getHTML()), str("public.html"));
        if (number(ptr(first, "types"), "count") == 0)
            send(items, "removeAllObjects");
        return items;
    }

    /// Reads all supported representations, including file lists during drag operations.
    static DataTransfer read(MemorySegment pb, boolean files) {
        var builder = DataTransfer.builder();
        var png = ptr(pb, "dataForType:", str("public.png"));
        if (png.address() != 0) {
            long length = number(png, "length");
            if (length > 0 && length <= Integer.MAX_VALUE)
                builder.putBytes(DataTransfer.IMAGE_PNG, ptr(png, "bytes").reinterpret(length).toArray(JAVA_BYTE));
        }
        var plain = ptr(pb, "stringForType:", str("public.utf8-plain-text"));
        var html = ptr(pb, "stringForType:", str("public.html"));
        if (plain.address() != 0)
            builder.putText(text(plain));
        if (html.address() != 0)
            builder.putHTML(text(html));
        if (files) {
            var items = ptr(pb, "pasteboardItems");
            var urls = new StringBuilder();
            for (long i = 0; i < number(items, "count"); i++) {
                var item = (MemorySegment) msg("pl", items, "objectAtIndex:", i);
                var raw = ptr(item, "stringForType:", str("public.file-url"));
                if (raw.address() == 0)
                    raw = ptr(item, "stringForType:", str("public.url"));
                if (raw.address() == 0)
                    continue;
                var nsURL = ptr(cls("NSURL"), "URLWithString:", raw);
                if (nsURL.address() == 0)
                    continue;
                var fileURL = flag(nsURL, "isFileURL") ? ptr(nsURL, "filePathURL") : NULL;
                var url = text(ptr(fileURL.address() != 0 ? fileURL : nsURL, "absoluteString"));
                if (!url.isEmpty())
                    urls.append(url).append("\r\n");
            }
            if (!urls.isEmpty())
                builder.putBytes(DataTransfer.TEXT_URI_LIST,
                        urls.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return builder.build();
    }

    /// Pasteboard snapshot.
    @Override
    public CompletableFuture<DataTransfer> readAsync() {
        try (var scope = pool()) {
            return CompletableFuture.completedFuture(read(board(), true));
        }
    }

    /// Checks the supported representations.
    @Override
    public boolean hasFormat(String mime) {
        return readAsync().join().hasMIME(mime);
    }

    /// Starts a modeless panel with a copied, fixed-layout Objective-C completion block.
    @Override
    public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(@Nullable WindowSurface owner,
            FileDialogRequest request) {
        var result = new CompletableFuture<@Unmodifiable List<Path>>();
        try (var scope = pool(); var a = Arena.ofConfined()) {
            boolean save = request.mode() == FileDialogMode.SAVE_FILE;
            var panel = save ? ptr(cls("NSSavePanel"), "savePanel") : ptr(cls("NSOpenPanel"), "openPanel");
            send(panel, "setTitle:", str(request.title()));
            if (!save) {
                boolean dirs = request.mode() == FileDialogMode.SELECT_DIRECTORY;
                set(panel, "setCanChooseDirectories:", dirs);
                set(panel, "setCanChooseFiles:", !dirs);
                set(panel, "setAllowsMultipleSelection:", request.mode() == FileDialogMode.OPEN_MULTIPLE);
            }
            if (request.defaultFileName() != null)
                send(panel, "setNameFieldStringValue:", str(request.defaultFileName()));
            if (request.initialDirectory() != null)
                send(panel, "setDirectoryURL:",
                        ptr(cls("NSURL"), "fileURLWithPath:",
                                str(request.initialDirectory().toAbsolutePath().toString())));
            var extensions = ptr(cls("NSMutableArray"), "array");
            request.filters().forEach(f -> f.extensions().forEach(ext -> send(extensions, "addObject:", str(ext))));
            if (number(extensions, "count") > 0)
                send(panel, "setAllowedFileTypes:", extensions);
            var block = a.allocate(40, 8);
            block.set(ADDRESS, 0, symbol("_NSConcreteStackBlock"));
            block.set(ADDRESS, 16, INVOKE);
            block.set(ADDRESS, 24, DESCRIPTOR);
            block.set(JAVA_LONG, 32, ++nextID);
            long id = nextID;
            PENDING.put(id, new RunnableDialog(this, ptr(panel, "retain"), save, result));
            try {
                if (owner instanceof MacOSWindowSurface window)
                    send(panel, "beginSheetModalForWindow:completionHandler:", window.window, block);
                else
                    send(panel, "beginWithCompletionHandler:", block);
            } catch (RuntimeException | Error failure) {
                if (PENDING.remove(id) != null)
                    send(panel, "release");
                throw failure;
            }
        }
        return result;
    }

    /// Resolves native URLs before the callback pool drains.
    private static void complete(RunnableDialog dialog, boolean ok) {
        var paths = new ArrayList<Path>();
        if (ok) {
            var urls = dialog.save ? ptr(cls("NSArray"), "arrayWithObject:", ptr(dialog.panel, "URL"))
                    : ptr(dialog.panel, "URLs");
            for (long i = 0; i < number(urls, "count"); i++)
                paths.add(Path.of(text(ptr((MemorySegment) msg("pl", urls, "objectAtIndex:", i), "path"))));
        }
        dialog.result.complete(List.copyOf(paths));
    }

    /// Cancels panels before host disposal.
    void close() {
        setChangeListener(null);
        listener = null;
        try (var scope = pool()) {
            for (long id : List.copyOf(PENDING.keySet())) {
                @Nullable
                var d = PENDING.get(id);
                if (d != null && d.owner == this) {
                    PENDING.remove(id);
                    send(d.panel, "cancel:", NULL);
                    send(d.panel, "release");
                    d.result.complete(List.of());
                }
            }
        }
    }

    /// Active clipboard observer.
    private @Nullable Runnable changeListener;

    /// Last notified pasteboard generation.
    private long changeCount;

    /// Check for external changes on activation without an idle timer.
    @Override
    public void setChangeListener(@Nullable Runnable next) {
        if ((changeListener == null) != (next == null)) {
            var center = ptr(cls("NSNotificationCenter"), "defaultCenter");
            var name = notificationName("NSApplicationDidBecomeActiveNotification");
            if (next != null) {
                changeCount = number(board(), "changeCount");
                var action = sel("clipboardChanged:");
                send(center, "addObserver:selector:name:object:", host.screenObserver, action, name, NULL);
            } else {
                send(center, "removeObserver:name:object:", host.screenObserver, name, NULL);
            }
        }
        changeListener = next;
    }

    /// Coalesces local writes and external generation changes.
    void checkClipboard() {
        if (changeListener == null)
            return;
        long next = number(board(), "changeCount");
        if (next == changeCount)
            return;
        changeCount = next;
        changeListener.run();
    }

    /// Dispatches workspace calls on the AppKit thread.
    private CompletableFuture<Boolean> launch(String value, boolean file, boolean reveal) {
        var result = new CompletableFuture<Boolean>();
        Runnable task = () -> {
            try (var scope = pool()) {
                var url = ptr(cls("NSURL"), file ? "fileURLWithPath:" : "URLWithString:", str(value));
                var workspace = ptr(cls("NSWorkspace"), "sharedWorkspace");
                if (url.address() == 0)
                    result.complete(false);
                else if (!reveal)
                    result.complete((byte) msg("bp", workspace, "openURL:", url) != 0);
                else {
                    send(workspace, "activateFileViewerSelectingURLs:", ptr(cls("NSArray"), "arrayWithObject:", url));
                    result.complete(true);
                }
            } catch (RuntimeException error) {
                result.completeExceptionally(error);
            }
        };
        if (host.loop.isPlatformThread())
            task.run();
        else
            host.loop.post(task);
        return result;
    }

    /// Handles safe external URIs.
    @Override
    public CompletableFuture<Boolean> openURI(java.net.URI uri) {
        return launch(DesktopLaunchCapability.validateExternalURI(uri).toASCIIString(), false, false);
    }

    /// Opens local files.
    @Override
    public CompletableFuture<Boolean> openPath(Path path) {
        return local(path, false);
    }

    /// Selects items in Finder.
    @Override
    public CompletableFuture<Boolean> revealInFileManager(Path path) {
        return local(path, true);
    }

    /// Avoids launching Finder for missing items.
    private CompletableFuture<Boolean> local(Path path, boolean reveal) {
        var p = DesktopLaunchCapability.validateLocalPath(path);
        return java.nio.file.Files.exists(p) ? launch(p.toString(), true, reveal)
                : CompletableFuture.completedFuture(false);
    }
}
