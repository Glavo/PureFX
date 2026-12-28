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
import static org.glavo.purefx.shader.JSLToIRLowerer.*;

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
        for (int row = 0; row < (phong ? 12 : 4); row++)
            fields.add(new UniformField("row" + row, VEC4));
        var block = new UniformBlock("VertexParams", 0, 0, 0, fields);
        inputs.add(input("position", VEC3, 0));
        outputs.add(POSITION);
        var point = vec(VEC4, new StageInputRef(inputs.getFirst()), new FloatLit(1));
        body.add(new StageOutputWrite(POSITION, transform(block, 0, point)));
        if (phong) {
            inputs.add(input("uv", VEC2, 1));
            inputs.add(input("quaternion", VEC4, 2));
            var q = new StageInputRef(inputs.get(2));
            var xyz = sw(q, "xyz");
            var products = local(body, "products", mul(TWO, mul(xyz, sw(q, "yzx"))));
            var cross = local(body, "crossTerms", mul(TWO, mul(sw(q, "zxy"), sw(q, "w"))));
            var squares = local(body, "squares", mul(TWO, mul(xyz, xyz)));
            var diagonal = local(body, "diagonal", sub(ONE, add(squares, sw(squares, "yzx"))));
            var plus = local(body, "plus", add(products, cross));
            var minus = local(body, "minus", sub(products, cross));
            var normal = vec(VEC3, sw(diagonal, "y"), sw(plus, "x"), sw(minus, "z"));
            var tangent = vec(VEC3, sw(minus, "x"), sw(diagonal, "z"), sw(plus, "y"));
            var sign = new Select(new Binary(BinaryOp.GE, sw(q, "w"), ZERO), ONE, new FloatLit(-1));
            var bitangent = mul(sign, vec(VEC3, sw(plus, "z"), sw(minus, "y"), sw(diagonal, "x")));
            varying(outputs, body, UV, new StageInputRef(inputs.get(1)));
            varying(outputs, body, WORLD, sw(transform(block, 4, point), "xyz"));
            varying(outputs, body, NORMAL, sw(transform(block, 8, vec(VEC4, normal, ZERO)), "xyz"));
            varying(outputs, body, TANGENT, sw(transform(block, 4, vec(VEC4, tangent, ZERO)), "xyz"));
            varying(outputs, body, BITANGENT, sw(transform(block, 4, vec(VEC4, bitangent, ZERO)), "xyz"));
        } else {
            for (var varying : VARYINGS) {
                var attr = input(varying.name(), varying.type(), varying.location() + 1);
                inputs.add(attr);
                varying(outputs, body, varying, new StageInputRef(attr));
            }
        }
        var entry = new ShaderFunction("vertexMain", ShaderStage.VERTEX, List.of(), null, inputs, outputs, body);
        return ShaderModule.builder(phong ? "PhongVertex" : "PrismVertex").uniform(block).function(entry).build();
    }

    private static final FloatLit ZERO = new FloatLit(0);
    private static final FloatLit ONE = new FloatLit(1);
    private static final FloatLit TWO = new FloatLit(2);
    private static final FloatLit EPSILON = new FloatLit(1e-8f);

    private static final StageInput UV = input("uv", VEC2, 0);
    private static final StageInput WORLD = input("world", VEC3, 1);
    private static final StageInput NORMAL = input("normal", VEC3, 2);
    private static final StageInput TANGENT = input("tangent", VEC3, 3);
    private static final StageInput BITANGENT = input("bitangent", VEC3, 4);
    private static final List<StageInput> PHONG_INPUTS = List.of(UV, WORLD, NORMAL, TANGENT, BITANGENT);

    private static Expr add(Expr a, Expr b) {
        return new Binary(BinaryOp.ADD, a, b);
    }

    private static Expr sub(Expr a, Expr b) {
        return new Binary(BinaryOp.SUB, a, b);
    }

    private static Expr mul(Expr a, Expr b) {
        return new Binary(BinaryOp.MUL, a, b);
    }

    private static Expr div(Expr a, Expr b) {
        return new Binary(BinaryOp.DIV, a, b);
    }

    private static Expr neg(Expr a) {
        return new Unary(UnaryOp.NEG, a);
    }

    private static Expr sw(Expr a, String mask) {
        return new Swizzle(a, mask);
    }

    private static Expr rgb(Expr a) {
        return sw(a, "xyz");
    }

    private static Expr length(Expr a) {
        return new IntrinsicCall(Intrinsic.LENGTH, List.of(a));
    }

    private static Expr positive(Expr a) {
        return new IntrinsicCall(Intrinsic.MAX, List.of(a, EPSILON));
    }

    private static Expr unit(Expr a) {
        return div(a, positive(length(a)));
    }

    private static Expr clamp(Expr a) {
        return new IntrinsicCall(Intrinsic.SATURATE, List.of(a));
    }

    private static Expr pow(Expr a, Expr b) {
        return new IntrinsicCall(Intrinsic.POW, List.of(a, positive(b)));
    }

    private static Expr local(List<Stmt> body, String name, Expr value) {
        body.add(new VarDecl(name, value.type(), value));
        return new VarRef(name, value.type());
    }

    private static void varying(List<StageOutput> outputs, List<Stmt> body, StageInput varying, Expr value) {
        var output = new StageOutput(varying.name(), varying.type(), null, varying.location(),
                varying.semanticName(), varying.semanticIndex(), false, false);
        outputs.add(output);
        body.add(new StageOutputWrite(output, value));
    }

    private static Expr map(ShaderModule.Builder builder, int slot, String name) {
        var texture = new TextureBinding(name, 0, 2 + slot * 2, slot, FLOAT);
        var sampler = new SamplerBinding(name + "Sampler", 0, 3 + slot * 2, slot);
        builder.texture(texture).sampler(sampler);
        return new TexSampleLOD(texture, sampler, new StageInputRef(UV), ZERO);
    }

    static ShaderModule phong(int lights, int maps) {
        if (lights < 0 || lights > 3 || maps < 0 || maps > 15)
            throw new IllegalArgumentException();
        var builder = ShaderModule.builder("Phong" + lights + "_" + maps);
        var fields = new ArrayList<UniformField>();
        for (String name : List.of("diffuseColor", "specularColor", "ambient", "eye")) {
            fields.add(new UniformField(name, VEC4));
        }
        for (int i = 0; i < 3; i++) {
            for (String name : List.of("position", "lightColor", "attenuation", "direction", "spotParams")) {
                fields.add(new UniformField(name + i, VEC4));
            }
        }
        var params = new UniformBlock("FragmentParams", 0, 1, 1, fields);
        builder.uniform(params);
        var body = new ArrayList<Stmt>();
        Expr diffuse = field(params, 0);
        if ((maps & 1) != 0)
            diffuse = mul(diffuse, map(builder, 0, "diffuseMap"));
        diffuse = local(body, "diffuse", diffuse);
        body.add(new If(new Binary(BinaryOp.EQ, sw(diffuse, "w"), ZERO), List.of(new Discard()), List.of()));

        Expr specular = rgb(field(params, 1));
        Expr power = sw(field(params, 1), "w");
        if ((maps & 2) != 0) {
            var texel = local(body, "specularTexel", rgb(map(builder, 1, "specularMap")));
            specular = mul(specular, texel);
            power = mul(power, dot(texel, vec(VEC3, new FloatLit(.299f), new FloatLit(.587f), new FloatLit(.114f))));
        }
        Expr normal = unit(new StageInputRef(NORMAL));
        if ((maps & 4) != 0) {
            var bump = local(body, "bump", sub(mul(TWO, rgb(map(builder, 2, "bumpMap"))), ONE));
            var x = mul(sw(bump, "x"), unit(new StageInputRef(TANGENT)));
            var y = mul(sw(bump, "y"), unit(new StageInputRef(BITANGENT)));
            normal = unit(add(add(x, y), mul(sw(bump, "z"), normal)));
        }

        Expr lighting = rgb(field(params, 2));
        Expr highlights = vec(VEC3, ZERO);
        if (lights > 0) {
            normal = local(body, "normal", normal);
            var eye = local(body, "eye", unit(sub(rgb(field(params, 3)), new StageInputRef(WORLD))));
            var reflection = local(body, "reflection", sub(mul(mul(TWO, normal), dot(normal, eye)), eye));
            for (int i = 0; i < lights; i++) {
                int index = 4 + i * 5;
                var position = field(params, index);
                var color = rgb(field(params, index + 1));
                var attenuation = field(params, index + 2);
                var direction = unit(rgb(field(params, index + 3)));
                var spot = field(params, index + 4);
                var point = new Binary(BinaryOp.GT, sw(position, "w"), new FloatLit(.5f));
                var delta = local(body, "delta" + i, sub(rgb(position), new StageInputRef(WORLD)));
                var distance = local(body, "distance" + i, length(delta));
                var ray = local(body, "ray" + i, new Select(point, div(delta, positive(distance)), neg(direction)));
                var cutoff = local(body, "cutoff" + i, sub(dot(neg(direction), ray), sw(spot, "y")));
                var width = positive(sub(sw(spot, "x"), sw(spot, "y")));
                Expr falloff = new Select(new Binary(BinaryOp.GT, sw(spot, "z"), ZERO),
                        pow(clamp(div(cutoff, width)), sw(spot, "z")),
                        new Select(new Binary(BinaryOp.GE, cutoff, ZERO), ONE, ZERO));
                var divisor = dot(rgb(attenuation), vec(VEC3, ONE, distance, mul(distance, distance)));
                Expr strength = new Select(new Binary(BinaryOp.LE, distance, sw(attenuation, "w")),
                        div(falloff, positive(divisor)), ZERO);
                var light = local(body, "light" + i, mul(color, new Select(point, strength, ONE)));
                lighting = add(lighting, mul(light, clamp(dot(normal, ray))));
                highlights = add(highlights, mul(light, pow(clamp(dot(reflection, ray)), power)));
            }
        }
        Expr result = add(mul(lighting, rgb(diffuse)), mul(highlights, specular));
        if ((maps & 8) != 0)
            result = add(result, rgb(map(builder, 3, "selfIllumMap")));
        body.add(new StageOutputWrite(COLOR, vec(VEC4, clamp(result), sw(diffuse, "w"))));
        var entry = new ShaderFunction("fragmentMain", ShaderStage.FRAGMENT, List.of(), null,
                PHONG_INPUTS, List.of(COLOR), body);
        return builder.function(entry).build();
    }
}
