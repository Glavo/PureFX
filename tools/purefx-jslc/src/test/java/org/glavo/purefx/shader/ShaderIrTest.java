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

import org.glavo.purefx.shader.bundle.ShaderEntryReflection;
import org.glavo.purefx.shader.emit.*;
import org.glavo.purefx.shader.ir.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.glavo.purefx.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

class ShaderIrTest {
    @Test
    void reflectsStd140ArraysAndVerifiesEveryTarget() {
        var weights = new UniformField("weights", VEC4, 8);
        var block = new UniformBlock("FragmentParams", 0, 1, 1, List.of(
                new UniformField("a", FLOAT), new UniformField("b", VEC3),
                new UniformField("c", FLOAT), weights));
        assertEquals(0, block.offsetBytes(0));
        assertEquals(16, block.offsetBytes(1));
        assertEquals(28, block.offsetBytes(2));
        assertEquals(32, block.offsetBytes(3));
        assertEquals(160, block.sizeBytes());
        assertThrows(IllegalArgumentException.class, () -> new UniformField("bad", VEC2, 2));

        var result = new StageOutput("color", VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "COLOR", 0, false, false);
        var element = new Expr.ArrayElement(new Expr.UniformFieldRef(block, weights), new Expr.IntLit(3));
        var fragment = new ShaderFunction("fragmentMain", ShaderStage.FRAGMENT, List.of(), null, List.of(),
                List.of(result), List.of(new Stmt.StageOutputWrite(result, element)));
        var module = ShaderModule.builder("Array").uniform(block).function(fragment).build();
        var reflection = ShaderEntryReflection.of(module, fragment);
        assertEquals(128, reflection.uniforms().getLast().sizeBytes());
        assertTrue(MslEmitter.emit(module).contains("weights[8]"));
        assertTrue(HlslEmitter.emit(module).contains("weights[8]"));
        for (var profile : GlslProfile.values()) {
            assertTrue(GlslEmitter.emit(module, fragment.name(), profile).contains("weights[8]"));
        }
        byte[] spirv = SpirvEmitter.emit(module, fragment.name());
        SpirvVerifier.verifyEntry(spirv, fragment.name(), ShaderStage.FRAGMENT);
        spirv[0] = 0;
        assertThrows(IllegalArgumentException.class, () -> SpirvVerifier.verify(spirv));
    }
}
