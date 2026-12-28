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

package org.glavo.purefx.internal.glass.spi.surface;

import org.glavo.purefx.internal.glass.base.geometry.IntRect;

import java.lang.foreign.MemorySegment;
import java.util.function.Consumer;

/// A tightly packed heap-backed BGRA lease. The recipient may retain the array after submission.
public final class HeapSoftwareFrame implements SoftwareFrame {
    private final int width, height;
    private final long id;
    private final MemorySegment pixels;
    private Consumer<IntRect> submit;

    public HeapSoftwareFrame(int width, int height, long id, byte[] bytes, Consumer<IntRect> submit) {
        if (width <= 0 || height <= 0 || (long) width * height * 4 != bytes.length)
            throw new IllegalArgumentException("Invalid pixel storage");
        this.width = width;
        this.height = height;
        this.id = id;
        this.pixels = MemorySegment.ofArray(bytes);
        this.submit = submit;
    }

    @Override public int width() { return width; }
    @Override public int height() { return height; }
    @Override public long frameID() { return id; }
    @Override public int strideBytes() { return width * 4; }
    @Override public boolean bgraOrder() { return true; }
    @Override public MemorySegment pixels() { return pixels; }
    @Override public void present() { present((IntRect) null); }
    @Override public void close() { submit = null; }

    @Override
    public void present(IntRect damage) {
        var action = submit;
        if (action == null)
            throw new IllegalStateException("Frame already released");
        submit = null;
        action.accept(damage);
    }
}
