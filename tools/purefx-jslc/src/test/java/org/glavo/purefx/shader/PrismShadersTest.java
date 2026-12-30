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

package org.glavo.purefx.shader;

import com.sun.scenario.effect.compiler.JSLC;
import org.glavo.purefx.shader.bundle.ShaderEntryReflection;
import org.glavo.purefx.shader.emit.*;
import org.glavo.purefx.shader.ir.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PrismShadersTest {
    @Test
    void lowersComposedPaintAndCoverage() throws Exception {
        String jsl = """
                param sampler imageTex;
                param float4 constants[2];
                float4 paint(float2 uv) {
                    return sample(imageTex, uv) * constants[0];
                }
                void main() {
                    color = paint(pos0) * jsl_vertexColor;
                    if (color.a == 0.0) discard;
                }
                """;
        var module = JSLToIRLowerer.lower("test", JSLC.getParserInfo(jsl).program);
        var entry = module.functions().getLast();
        assertEquals(32, ShaderEntryReflection.of(module, entry).uniformSizeBytes());
        assertEquals(0, module.textures().getFirst().hlslRegister());
        assertEquals(1, module.uniforms().getFirst().binding());
        var gl = GLSLEmitter.emit(module, entry.name(), GLSLProfile.GLSL_330);
        assertTrue(gl.contains("textureLod(imageTex"));
        assertTrue(gl.contains("discard;"));
        for (var profile : List.of(GLSLProfile.GLSL_120, GLSLProfile.ESSL_100)) {
            var source = GLSLEmitter.emit(module, entry.name(), profile);
            assertTrue(source.contains("uniform vec4 p1_0_constants[2];"));
            assertTrue(source.contains("texture2D(imageTex"));
            assertTrue(source.contains("gl_FragColor"));
            assertFalse(source.contains("layout("));
        }
        var intermediate = GLSLEmitter.emit(module, entry.name(), GLSLProfile.GLSL_140);
        assertTrue(intermediate.contains("layout(std140)"));
        assertFalse(intermediate.contains("layout(location"));
        assertFalse(intermediate.contains("} uniform_"));
        assertTrue(intermediate.contains("p1_0_constants[2]"));
        var binary = SPIRVEmitter.emit(module, entry.name());
        SPIRVVerifier.verifyEntry(binary, entry.name(), ShaderStage.FRAGMENT);
        assertArrayEquals(binary, SPIRVEmitter.emit(module, entry.name()));
    }

    @Test
    void compatiblePhongVariants() {
        var vertex = PrismShaders.vertex(true);
        var stage = vertex.functions().getFirst();
        var layout = ShaderEntryReflection.of(vertex, stage);
        assertEquals(192, layout.uniformSizeBytes());
        assertEquals(List.of(0, 12, 20), layout.vertexInputs().stream().map(a -> a.offsetBytes()).toList());
        assertEquals(64, PrismShaders.vertex(false).uniforms().getFirst().sizeBytes());
        for (int lights = 0; lights <= 3; lights++) {
            for (int mask = 0; mask < 16; mask++) {
                var fragment = PrismShaders.phong(lights, mask);
                assertEquals("Phong" + lights + "_" + mask, fragment.name());
                var entry = fragment.functions().getFirst();
                assertEquals(304, ShaderEntryReflection.of(fragment, entry).uniformSizeBytes());
                for (var input : entry.inputs()) {
                    var output = stage.outputs().get(input.location() + 1);
                    assertEquals(output.location(), input.location());
                    assertEquals(output.type(), input.type());
                }
                int slots = 0;
                for (var texture : fragment.textures())
                    slots |= 1 << texture.hlslRegister();
                assertEquals(mask, slots);
                SPIRVVerifier.verifyEntry(SPIRVEmitter.emit(fragment, entry.name()), entry.name(), entry.stage());
            }
        }
    }
}
