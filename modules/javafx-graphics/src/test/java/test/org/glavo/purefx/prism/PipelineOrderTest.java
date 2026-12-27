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

package test.org.glavo.purefx.prism;

import org.glavo.purefx.internal.prism.PurePipelineRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PipelineOrderTest {
    @Test
    void platformDefaults() {
        assertEquals(List.of("d3d11", "vk", "gl", "sw"), PurePipelineRegistry.order("win32", 8, null));
        assertEquals(List.of("gl", "d3d11", "sw"), PurePipelineRegistry.order("win32", 4, null));
        assertEquals(List.of("vk", "gl", "gles", "sw"), PurePipelineRegistry.order("xdg", 8, null));
        assertEquals(List.of("mtl", "gl", "sw"), PurePipelineRegistry.order("macos", 8, null));
        assertEquals(List.of("sw"), PurePipelineRegistry.order("headless", 8, null));
    }

    @Test
    void explicitOrder() {
        assertEquals(List.of("sw"), PurePipelineRegistry.order("win32", 8, "sw"));
        assertEquals(List.of("vk", "gl", "sw"), PurePipelineRegistry.order("win32", 8, " VK,gl, GL, "));
        assertEquals(List.of("mtl", "gl", "sw"), PurePipelineRegistry.order("macos", 8, "mtl"));
    }
}
