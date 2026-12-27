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

package org.glavo.purefx.internal.prism.hal.gl;

import org.jetbrains.annotations.NotNullByDefault;

/// WNDCLASSEXW fields used by the hidden WGL window.
@NotNullByDefault
record WGLClassLayout(int size, int align, int lpfnWndProcOffset, int hInstanceOffset,
                             int lpszClassNameOffset) {
    /// Returns the Windows SDK layout for the process pointer width.
    public static WGLClassLayout forPointerSize(int bytes) {
        return switch (bytes) {
            case 4 -> new WGLClassLayout(48, 4, 8, 20, 40);
            case 8 -> new WGLClassLayout(80, 8, 8, 24, 64);
            default -> throw new IllegalArgumentException("Invalid Windows pointer width");
        };
    }

    /// Some drivers signal missing extensions with small integers or all bits set.
    public boolean isMissing(long address) {
        return (address >= 0 && address <= 3) || address == -1L || (align == 4 && address == 0xffff_ffffL);
    }
}
