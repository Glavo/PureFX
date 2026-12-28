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

package org.glavo.purefx.internal.prism.hal;

import java.util.LinkedHashSet;

/// Tracks render-thread resources until explicit release or device shutdown.
public final class ResourceLifecycleTracker implements AutoCloseable {
    private final Thread owner = Thread.currentThread();
    private final LinkedHashSet<AutoCloseable> resources = new LinkedHashSet<>();
    private boolean closed;

    public void checkOpen() {
        if (Thread.currentThread() != owner)
            throw new IllegalStateException("Wrong GPU thread");
        if (closed)
            throw new IllegalStateException("Closed GPU device");
    }

    public <T extends AutoCloseable> T track(T resource) {
        checkOpen();
        resources.add(resource);
        return resource;
    }

    public void release(AutoCloseable resource) {
        checkOpen();
        resources.remove(resource);
    }

    @Override
    public void close() {
        if (closed)
            return;
        checkOpen();
        RuntimeException failure = null;
        while (!resources.isEmpty()) {
            try {
                resources.removeLast().close();
            } catch (Exception e) {
                if (failure == null)
                    failure = new IllegalStateException("GPU resource release failed", e);
                else
                    failure.addSuppressed(e);
            }
        }
        closed = true;
        if (failure != null)
            throw failure;
    }
}
