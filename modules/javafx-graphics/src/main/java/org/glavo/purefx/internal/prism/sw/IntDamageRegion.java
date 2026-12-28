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

import com.sun.javafx.geom.Rectangle;

/// Half-open dirty bounds in physical pixels.
public final class IntDamageRegion {
    private int left, top, right, bottom;

    public boolean isEmpty() {
        return left >= right || top >= bottom;
    }

    public void clear() {
        left = top = right = bottom = 0;
    }

    public void add(int x0, int y0, int x1, int y1) {
        if (x0 >= x1 || y0 >= y1)
            return;
        if (isEmpty()) {
            left = x0;
            top = y0;
            right = x1;
            bottom = y1;
        } else {
            left = Math.min(left, x0);
            top = Math.min(top, y0);
            right = Math.max(right, x1);
            bottom = Math.max(bottom, y1);
        }
    }

    public void copyTo(Rectangle out) {
        out.setBounds(left, top, right - left, bottom - top);
    }
}
