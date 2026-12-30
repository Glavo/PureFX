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

package test.org.glavo.purefx.prism.shader;

import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;
import org.glavo.purefx.internal.prism.shader.PureShaderLayout;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PureShaderCatalogTest {
    @Test
    void loadsEveryTargetFromTheModule() {
        var names = PureShaderCatalog.names();
        assertEquals(355, names.size());
        assertEquals(names.stream().sorted().distinct().toList(), names);
        for (String name : names) {
            var shader = PureShaderCatalog.get(name);
            assertEquals(name, shader.name());
            assertEquals(0, shader.byteSize() % 16, name);
            assertTrue(shader.source("glsl120").startsWith("#version 120"), name);
            assertTrue(shader.source("glsl140").startsWith("#version 140"), name);
            var es2 = shader.source("essl100");
            assertTrue(es2.startsWith("#version 100"), name);
            assertFalse(es2.contains("layout("), name);
            assertFalse(es2.contains("[v_i]"), name);
            assertTrue(shader.source("glsl330").startsWith("#version 330 core"), name);
            assertTrue(shader.source("essl300").startsWith("#version 300 es"), name);
            String entry = name.endsWith("Vertex") ? "vertexMain" : "fragmentMain";
            assertTrue(shader.source("msl").contains(entry + "("), name);
            assertTrue(shader.source("hlsl5").contains(entry + "("), name);
            var binary = ByteBuffer.wrap(shader.bytes("spv")).order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(0x07230203, binary.getInt(), name);
            assertEquals(0x00010300, binary.getInt(), name);
        }
        assertThrows(IllegalArgumentException.class, () -> PureShaderCatalog.get("Missing"));
    }

    @Test
    void decoraAndPrismUseStableOffsetsAndSamplerSlots() {
        var shadow = PureShaderCatalog.get("LinearConvolveShadow");
        assertEquals(0, shadow.offset(PureShaderLayout.ID_count));
        assertEquals(16, shadow.offset(PureShaderLayout.ID_offset));
        assertEquals(32, shadow.offset(PureShaderLayout.ID_shadowColor));
        assertEquals(48, shadow.offset(PureShaderLayout.ID_weights));
        assertEquals(48 + 32 * 16, shadow.byteSize());
        assertEquals(-1, shadow.offset(PureShaderLayout.ID_gamma));

        var lcd = PureShaderCatalog.get("Solid_TextureSecondPassLCD");
        assertEquals(0, lcd.offset(PureShaderLayout.ID_gamma));
        assertEquals(List.of("dstColor", "glyphColor"), lcd.samplers());
        var blend = PureShaderCatalog.get("Blend_SRC_OVER");
        assertEquals(0, blend.offset(PureShaderLayout.ID_opacity));
        assertEquals(List.of("botImg", "topImg"), blend.samplers());
        var spot = PureShaderCatalog.get("PhongLighting_SPOT");
        assertEquals(16, spot.offset(PureShaderLayout.ID_lightColor));
        assertEquals(32, spot.offset(PureShaderLayout.ID_kvals));
        assertEquals(160, spot.offset(PureShaderLayout.ID_surfaceScale));
        assertEquals(204, spot.offset(PureShaderLayout.ID_lightSpecularExponent));
        assertEquals(List.of("", "specularMap", "", "selfIllumMap"), PureShaderCatalog.get("Phong3_10").samplers());
    }
}
