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

package org.glavo.purefx.internal.font;

import org.glavo.purefx.internal.font.FontDirectoryScanner.Entry;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Persistent directory index. Missing, incompatible or corrupt files are rebuilt on demand.
@SuppressWarnings("exports")
@NotNullByDefault
public final class FontIndexCache {
    /// File signature "OFIX".
    private static final int MAGIC = 0x4F464958;

    /// Increment when the binary layout or metadata interpretation changes.
    private static final int VERSION = 3;

    /// Minimum number of uncached font files before fanning out across worker threads.
    private static final int PARALLEL_THRESHOLD = 16;

    /// Upper bound on short-lived indexing worker threads (including the calling thread).
    private static final int MAX_WORKERS = 4;

    /// Null disables both reads and writes.
    private final @Nullable Path cacheFile;

    /// The modification time and size cover every face in the same collection.
    @NotNullByDefault
    private record Snapshot(long modifiedNanos, long size, @Unmodifiable List<Entry> entries) {}

    /// Uses a single cache file for a set of scan roots, or scans without caching when null.
    public FontIndexCache(@Nullable Path cacheFile) {
        this.cacheFile = cacheFile == null ? null : cacheFile.toAbsolutePath().normalize();
    }

    /// Per-user system font index, configurable via `purefx.font.indexCache` and `purefx.font.indexCacheFile`.
    public static FontIndexCache systemDefault() {
        if (!Boolean.parseBoolean(System.getProperty("purefx.font.indexCache", "true")))
            return new FontIndexCache(null);
        @Nullable
        String explicit = System.getProperty("purefx.font.indexCacheFile");
        if (explicit != null && !explicit.isBlank()) {
            try {
                return new FontIndexCache(Path.of(explicit));
            } catch (InvalidPathException ignored) {
                return new FontIndexCache(null);
            }
        }
        @Nullable
        String home = System.getProperty("user.home");
        if (home == null || home.isBlank())
            return new FontIndexCache(null);
        try {
            return new FontIndexCache(Path.of(home, ".cache", "purefx", "font-index.bin"));
        } catch (InvalidPathException ignored) {
            return new FontIndexCache(null);
        }
    }

    /// Returns whether this cache is configured with a backing file path.
    public boolean isEnabled() {
        return cacheFile != null;
    }

    /// Performs a lightweight check for an existing cache file without scanning font directories.
    public boolean hasReadableCache() {
        return cacheFile != null && Files.isRegularFile(cacheFile);
    }

    /// Scans to the default depth, preserving the ordering of a fresh scan.
    public @Unmodifiable List<Entry> scan(Path... directories) {
        return scan(FontDirectoryScanner.DEFAULT_MAX_DEPTH, directories);
    }

    /// Reuses unchanged canonical paths and drops absent files from the index.
    public @Unmodifiable List<Entry> scan(int maxDepth, Path... directories) {
        return scanFiles(FontDirectoryScanner.files(maxDepth, directories));
    }

    /// Scans a pre-enumerated map of font files, reading missing or modified entries in parallel when large.
    public @Unmodifiable List<Entry> scanFiles(Map<Path, BasicFileAttributes> files) {
        @Nullable
        Map<Path, Snapshot> previous = cacheFile == null ? null : load(cacheFile);
        int total = files.size();
        var paths = new Path[total];
        var modified = new long[total];
        var sizes = new long[total];
        @Nullable
        Snapshot[] snapshots = new Snapshot[total];
        var dirty = new ArrayList<Integer>();
        int idx = 0;
        for (var file : files.entrySet()) {
            Path path = file.getKey();
            long mtime = file.getValue().lastModifiedTime().to(TimeUnit.NANOSECONDS);
            long size = file.getValue().size();
            paths[idx] = path;
            modified[idx] = mtime;
            sizes[idx] = size;
            @Nullable
            Snapshot snapshot = previous == null ? null : previous.get(path);
            if (snapshot == null || mtime != snapshot.modifiedNanos || size != snapshot.size)
                dirty.add(idx);
            else
                snapshots[idx] = snapshot;
            idx++;
        }
        if (!dirty.isEmpty()) {
            int threads = dirty.size() >= PARALLEL_THRESHOLD
                    ? Math.min(MAX_WORKERS, Runtime.getRuntime().availableProcessors())
                    : 1;
            if (threads <= 1) {
                for (int slot : dirty) {
                    @Nullable
                    @Unmodifiable
                    List<Entry> entries = FontDirectoryScanner.read(paths[slot]);
                    if (entries != null)
                        snapshots[slot] = new Snapshot(modified[slot], sizes[slot], entries);
                }
            } else {
                var cursor = new AtomicInteger();
                var failure = new AtomicReference<@Nullable Throwable>();
                runWorkers(threads, () -> {
                    while (failure.get() == null) {
                        int pos = cursor.getAndIncrement();
                        if (pos >= dirty.size())
                            return;
                        int slot = dirty.get(pos);
                        try {
                            @Nullable
                            @Unmodifiable
                            List<Entry> entries = FontDirectoryScanner.read(paths[slot]);
                            if (entries != null)
                                snapshots[slot] = new Snapshot(modified[slot], sizes[slot], entries);
                        } catch (Throwable error) {
                            failure.compareAndSet(null, error);
                            return;
                        }
                    }
                });
                rethrowIfPresent(failure.get());
            }
        }
        var updated = new LinkedHashMap<Path, Snapshot>();
        var result = new ArrayList<Entry>();
        for (int i = 0; i < total; i++) {
            @Nullable
            Snapshot snapshot = snapshots[i];
            if (snapshot == null)
                continue;
            result.addAll(snapshot.entries);
            if (cacheFile != null)
                updated.put(paths[i], snapshot);
        }
        if (cacheFile != null && !updated.equals(previous))
            store(cacheFile, updated);
        return List.copyOf(result);
    }

    /// Reads an ordered collection of font files, using bounded parallelism for large batches.
    public static @Unmodifiable List<Entry> readFiles(Collection<Path> paths) {
        int total = paths.size();
        if (total == 0)
            return List.of();
        Path[] array = paths.toArray(Path[]::new);
        @SuppressWarnings("unchecked")
        @Nullable
        List<Entry>[] results = new List[total];
        int threads = total >= PARALLEL_THRESHOLD
                ? Math.min(MAX_WORKERS, Runtime.getRuntime().availableProcessors())
                : 1;
        if (threads <= 1) {
            for (int i = 0; i < total; i++)
                results[i] = FontDirectoryScanner.read(array[i]);
        } else {
            var cursor = new AtomicInteger();
            var failure = new AtomicReference<@Nullable Throwable>();
            runWorkers(threads, () -> {
                while (failure.get() == null) {
                    int i = cursor.getAndIncrement();
                    if (i >= total)
                        return;
                    try {
                        results[i] = FontDirectoryScanner.read(array[i]);
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                        return;
                    }
                }
            });
            rethrowIfPresent(failure.get());
        }
        var merged = new ArrayList<Entry>();
        for (int i = 0; i < total; i++) {
            @Nullable
            List<Entry> entries = results[i];
            if (entries != null)
                merged.addAll(entries);
        }
        return List.copyOf(merged);
    }

    /// Executes `work` across `threads - 1` short-lived daemon workers plus the calling thread.
    private static void runWorkers(int threads, Runnable work) {
        var workers = new Thread[threads - 1];
        for (int i = 0; i < workers.length; i++) {
            workers[i] = Thread.ofPlatform().daemon(true).name("PureFX-Font-Scan-" + i).start(work);
        }
        try {
            work.run();
        } finally {
            boolean interrupted = false;
            for (Thread worker : workers) {
                while (true) {
                    try {
                        worker.join();
                        break;
                    } catch (InterruptedException ignored) {
                        interrupted = true;
                    }
                }
            }
            if (interrupted)
                Thread.currentThread().interrupt();
        }
    }

    /// Propagates any error or runtime failure captured on a worker thread.
    private static void rethrowIfPresent(@Nullable Throwable error) {
        if (error instanceof Error fatal)
            throw fatal;
        if (error instanceof RuntimeException runtime)
            throw runtime;
        if (error != null)
            throw new IllegalStateException("Font scan worker failed", error);
    }

    /// Verifies the stream checksum before returning any entries.
    private static @Nullable Map<Path, Snapshot> load(Path path) {
        var crc = new CRC32();
        try (var in = new DataInputStream(new CheckedInputStream(
                new BufferedInputStream(Files.newInputStream(path)), crc))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION)
                return null;
            int count = in.readInt();
            if (count < 0)
                return null;
            var snapshots = new HashMap<Path, Snapshot>();
            for (int i = 0; i < count; i++) {
                var file = Path.of(in.readUTF());
                long modified = in.readLong(), size = in.readLong();
                int faces = in.readInt();
                if (!file.isAbsolute() || size < 0 || faces < 0)
                    return null;
                var entries = new ArrayList<Entry>();
                for (int j = 0; j < faces; j++)
                    entries.add(readEntry(in, file));
                snapshots.put(file, new Snapshot(modified, size, List.copyOf(entries)));
            }
            int checksum = (int) crc.getValue();
            if (checksum != in.readInt() || in.read() != -1)
                return null;
            return snapshots;
        } catch (IOException | InvalidPathException ignored) {
            return null;
        }
    }

    /// Decodes one face without opening its font file.
    private static Entry readEntry(DataInputStream in, Path path) throws IOException {
        int index = in.readInt();
        String name = in.readUTF();
        int flags = in.readUnsignedByte();
        var style = new FontStyle(in.readUnsignedShort(), in.readUnsignedShort(),
                (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0);
        long lo = in.readLong(), hi = in.readLong(), pages = in.readLong();
        int count = in.readUnsignedShort();
        var families = new ArrayList<String>();
        for (int i = 0; i < count; i++)
            families.add(in.readUTF());
        return new Entry(name, style, path, index, lo, hi, pages,
                (flags & 8) != 0, (flags & 16) != 0, (flags & 32) != 0, families, in.readUTF(), in.readUTF());
    }

    /// An interrupted or failed rewrite leaves the original index intact.
    private static void store(Path path, Map<Path, Snapshot> snapshots) {
        @Nullable
        Path parent = path.getParent();
        if (parent == null)
            return;
        try {
            Files.createDirectories(parent);
            var temporary = Files.createTempFile(parent, "purefx-font-", ".tmp");
            try {
                var crc = new CRC32();
                try (var out = new DataOutputStream(new CheckedOutputStream(
                        new BufferedOutputStream(Files.newOutputStream(temporary)), crc))) {
                    out.writeInt(MAGIC);
                    out.writeInt(VERSION);
                    out.writeInt(snapshots.size());
                    for (var file : snapshots.entrySet()) {
                        var snapshot = file.getValue();
                        out.writeUTF(file.getKey().toString());
                        out.writeLong(snapshot.modifiedNanos);
                        out.writeLong(snapshot.size);
                        out.writeInt(snapshot.entries.size());
                        for (Entry entry : snapshot.entries)
                            writeEntry(out, entry);
                    }
                    out.writeInt((int) crc.getValue());
                }
                try {
                    Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException ignored) {
            // Caching is optional on read-only or non-atomic file systems.
        }
    }

    /// Face flags share a byte. OS/2 weight, width and the name count are unsigned shorts.
    private static void writeEntry(DataOutputStream out, Entry entry) throws IOException {
        out.writeInt(entry.faceIndex());
        out.writeUTF(entry.familyName());
        FontStyle style = entry.style();
        out.writeByte((style.italic() ? 1 : 0) | (style.oblique() ? 2 : 0) | (style.monospace() ? 4 : 0)
                | (entry.variable() ? 8 : 0) | (entry.colorOutlines() ? 16 : 0) | (entry.colorBitmaps() ? 32 : 0));
        out.writeShort(style.weightClass());
        out.writeShort(style.widthClass());
        out.writeLong(entry.unicodeRangeLo());
        out.writeLong(entry.unicodeRangeHi());
        out.writeLong(entry.codePageRange());
        out.writeShort(entry.localizedFamilies().size());
        for (String family : entry.localizedFamilies())
            out.writeUTF(family);
        out.writeUTF(entry.fullName());
        out.writeUTF(entry.postScriptName());
    }
}
