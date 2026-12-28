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

package org.glavo.purefx.internal.prism.sw;

import com.sun.prism.impl.BaseMesh;
import com.sun.prism.impl.Disposer;

import java.util.Arrays;

final class PureSWMesh extends BaseMesh {
    static final int STRIDE = 9;
    private static int count;
    private final PureSWResourceFactory factory;
    private final Lifetime lifetime;
    float[] vertices;
    int[] indices;

    private static final class Lifetime implements Disposer.Record {
        boolean disposed;

        @Override
        public void dispose() {
            if (disposed)
                return;
            disposed = true;
            count--;
        }
    }

    PureSWMesh(PureSWResourceFactory factory) {
        super(new Lifetime());
        lifetime = (Lifetime) disposerRecord;
        this.factory = factory;
        count++;
    }

    @Override
    public boolean buildNativeGeometry(float[] data, int length, short[] faces, int size) {
        if (!isValid() || length == 0 || size == 0)
            return false;
        vertices = Arrays.copyOf(data, length);
        indices = new int[size];
        for (int i = 0; i < size; i++)
            indices[i] = Short.toUnsignedInt(faces[i]);
        return true;
    }

    @Override
    public boolean buildNativeGeometry(float[] data, int length, int[] faces, int size) {
        if (!isValid() || length == 0 || size == 0)
            return false;
        vertices = Arrays.copyOf(data, length);
        indices = Arrays.copyOf(faces, size);
        return true;
    }

    @Override
    public boolean isValid() {
        return !lifetime.disposed && !factory.isDisposed();
    }

    @Override
    public int getCount() {
        return count;
    }

    @Override
    public void dispose() {
        lifetime.dispose();
        vertices = null;
        indices = null;
    }
}
