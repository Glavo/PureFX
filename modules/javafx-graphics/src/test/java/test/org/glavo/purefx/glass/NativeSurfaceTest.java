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

package test.org.glavo.purefx.glass;

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.glass.spi.surface.NativeSurfaceKind;
import org.glavo.purefx.internal.glass.xdg.internal.wayland.WaylandCaption;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.*;

class NativeSurfaceTest {
    @Test
    void snapshotPreservesDistinctIdentifiersWithoutCallingBackIntoGlass() {
        class Window implements NativeHandleCapability {
            long handle = 10;

            @Override
            public long nativeHandle() {
                return handle;
            }

            @Override
            public NativeSurfaceKind nativeSurfaceKind() {
                return NativeSurfaceKind.MACOS_CALAYER;
            }

            @Override
            public long nativeDisplayHandle() {
                return handle + 1;
            }

            @Override
            public long nativeWindowHandle() {
                return handle + 2;
            }

            @Override
            public long nativeViewHandle() {
                return handle + 3;
            }
        }
        var window = new Window();
        var snapshot = window.snapshot();
        assertEquals(snapshot, window.snapshot());
        window.handle = 20;
        assertNotEquals(snapshot, window.snapshot());
        assertEquals(10, snapshot.nativeHandle());
        assertEquals(11, snapshot.nativeDisplayHandle());
        assertEquals(12, snapshot.nativeWindowHandle());
        assertEquals(13, snapshot.nativeViewHandle());
        assertEquals(NativeSurfaceKind.MACOS_CALAYER, snapshot.nativeSurfaceKind());
        assertEquals(0, snapshot.nativeTopInset());
    }

    @Test
    void captionOccupiesOnlyTheReservedBGRARows() {
        int width = 150, top = 30;
        var data = MemorySegment.ofArray(new byte[4 * width * (top + 1)]);
        WaylandCaption.paint(data, width, top);
        var pixel = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
        assertEquals(0xff333840, data.getAtIndex(pixel, 0));
        assertEquals(0xffa02c35, data.getAtIndex(pixel, width - 1));
        assertEquals(0xfff0f0f0, data.getAtIndex(pixel, top / 2 * width + width - 1 - top / 2));
        assertEquals(0, data.getAtIndex(pixel, width * top));
    }
}
