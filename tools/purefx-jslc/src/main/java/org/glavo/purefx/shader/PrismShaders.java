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

import org.glavo.purefx.shader.ir.*;
import org.glavo.purefx.shader.ir.Expr.*;
import org.glavo.purefx.shader.ir.Stmt.*;

import java.util.ArrayList;
import java.util.List;

import static org.glavo.purefx.shader.ir.ShaderType.*;
import static org.glavo.purefx.shader.JslToIrLowerer.*;

/// Shared Prism vertex layouts and Phong material specializations.
final class PrismShaders {
    private static final StageOutput POSITION = new StageOutput("position", VEC4, ShaderBuiltIn.POSITION,
            0, "SV_Position", 0, false, false);

    private PrismShaders() {}

    private static Expr vec(ShaderType type, Expr... lanes) {
        return new Construct(type, List.of(lanes));
    }

    private static Expr dot(Expr a, Expr b) {
        return new IntrinsicCall(Intrinsic.DOT, List.of(a, b));
    }

    private static UniformFieldRef field(UniformBlock block, int index) {
        return new UniformFieldRef(block, block.fields().get(index));
    }

    private static Expr transform(UniformBlock block, int row, Expr point) {
        return vec(VEC4, dot(field(block, row), point), dot(field(block, row + 1), point),
                dot(field(block, row + 2), point), dot(field(block, row + 3), point));
    }

    static ShaderModule vertex(boolean phong) {
        var inputs = new ArrayList<StageInput>();
        var outputs = new ArrayList<StageOutput>();
        var body = new ArrayList<Stmt>();
        var fields = new ArrayList<UniformField>();
        for (int row = 0; row < (phong ? 12 : 4); row++) fields.add(new UniformField("row" + row, VEC4));
        var block = new UniformBlock("VertexParams", 0, 0, 0, fields);
        inputs.add(input("position", VEC3, 0));
        outputs.add(POSITION);
        var point = vec(VEC4, new StageInputRef(inputs.getFirst()), new FloatLit(1));
        body.add(new StageOutputWrite(POSITION, transform(block, 0, point)));
        for (var varying : VARYINGS) {
            var attr = input(varying.name(), varying.type(), varying.location() + 1);
            inputs.add(attr);
            var result = new StageOutput(varying.name(), varying.type(), null, varying.location(),
                    varying.semanticName(), varying.semanticIndex(), false, false);
            outputs.add(result);
            body.add(new StageOutputWrite(result, new StageInputRef(attr)));
        }
        var entry = new ShaderFunction("vertexMain", ShaderStage.VERTEX, List.of(), null, inputs, outputs, body);
        return ShaderModule.builder("PrismVertex").uniform(block).function(entry).build();
    }
}
