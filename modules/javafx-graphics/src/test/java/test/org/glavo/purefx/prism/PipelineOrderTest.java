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

import com.sun.prism.GraphicsPipeline.ShaderType;
import org.glavo.purefx.internal.prism.PurePipelineRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PipelineOrderTest {
    @Test
    void runtimeTypeAndCapabilitiesIdentifyTheCanonicalBackend() {
        checkBackend("d3d11", "D3D11Pipeline", ShaderType.HLSL);
        checkBackend("vk", "VulkanPipeline", ShaderType.SPIRV);
        checkBackend("mtl", "MetalPipeline", ShaderType.MSL);
        checkBackend("gl", "GLPipeline", ShaderType.GLSL);
        checkBackend("gles", "GLESPipeline", ShaderType.GLSL);
        checkBackend("sw", "SWPipeline", null);
    }

    private static void checkBackend(String name, String type, ShaderType shader) {
        var pipeline = PurePipelineRegistry.create(name);
        assertEquals(name, pipeline.getBackendName());
        assertEquals(shader != null, pipeline.isHardwareAccelerated());
        String className = pipeline.getClass().getName();
        assertEquals(type, className.substring(className.lastIndexOf('.') + 1));
        for (var candidate : ShaderType.values()) {
            assertEquals(candidate == shader, pipeline.supportsShaderType(candidate));
        }
    }

    @Test
    void platformDefaults() {
        assertEquals(List.of("d3d11", "gl", "sw"), PurePipelineRegistry.order("win32", 8, null));
        assertEquals(List.of("gl", "d3d11", "sw"), PurePipelineRegistry.order("win32", 4, null));
        assertEquals(List.of("vk", "gl", "gles", "sw"), PurePipelineRegistry.order("xdg", 8, null));
        assertEquals(List.of("mtl", "gl", "sw"), PurePipelineRegistry.order("macos", 8, null));
        assertEquals(List.of("sw"), PurePipelineRegistry.order("Headless", 8, null));
        assertEquals(List.of("sw"), PurePipelineRegistry.order("headless", 4, null));
    }

    @Test
    void explicitOrderDoesNotAppendFallbacks() {
        for (String name : List.of("d3d11", "vk", "mtl", "gl", "gles", "sw")) {
            assertEquals(List.of(name), PurePipelineRegistry.order(name));
        }
        assertEquals(List.of("vk", "gl"), PurePipelineRegistry.order(" VK,gl, GL, "));
        assertEquals(List.of(), PurePipelineRegistry.order(" ,unknown, "));
        assertEquals(List.of(), PurePipelineRegistry.order(""));
    }

    @Test
    void aliasesPreserveFirstOccurrence() {
        assertEquals(List.of("d3d11", "sw"), PurePipelineRegistry.order(" D3D , sw "));
        assertEquals(List.of("mtl", "gl", "gles", "sw"),
                PurePipelineRegistry.parseOrder("mtl,es2,sw", false, false));
        assertEquals(List.of("gl", "gles", "sw"), PurePipelineRegistry.parseOrder("es2,sw", false, false));
        assertEquals(List.of("gles", "sw"), PurePipelineRegistry.parseOrder("es2,sw", true, false));
        assertEquals(List.of("gl", "vk", "mtl", "d3d11", "sw"),
                PurePipelineRegistry.order("OpenGL, Vulkan, gl, Metal, vk, D3D11, d3d, mtl, sw"));
        assertEquals(List.of("sw"), PurePipelineRegistry.order("unknown, J2D, sw"));
    }
}
