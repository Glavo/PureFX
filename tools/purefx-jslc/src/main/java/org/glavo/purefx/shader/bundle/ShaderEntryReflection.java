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

package org.glavo.purefx.shader.bundle;

import org.glavo.purefx.shader.ir.*;
import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Complete host binding contract for one named entry.
@NotNullByDefault
@SuppressWarnings("exports")
public record ShaderEntryReflection(String name,
        ShaderStage stage,
        int uniformSizeBytes,
        @Unmodifiable List<UniformFieldReflection> uniforms,
        @Unmodifiable List<ResourceBindingReflection> bindings,
        @Unmodifiable List<VertexAttributeReflection> vertexInputs) {
    /// Takes a snapshot in declaration order.
    public ShaderEntryReflection {
        uniforms = List.copyOf(uniforms);
        bindings = List.copyOf(bindings);
        vertexInputs = List.copyOf(vertexInputs);
    }

    /// Reflects the module-wide descriptor layout, including unused compatible slots.
    public static ShaderEntryReflection of(ShaderModule module, ShaderFunction entry) {
        var fields = new java.util.ArrayList<UniformFieldReflection>();
        var resources = new java.util.ArrayList<ResourceBindingReflection>();
        var attributes = new java.util.ArrayList<VertexAttributeReflection>();
        int size = 0;
        for (var block : module.uniforms()) {
            resources.add(new ResourceBindingReflection(block.name(), ResourceKind.UNIFORM_BUFFER,
                    block.set(), block.binding(), block.hlslRegister()));
            for (int i = 0; i < block.fields().size(); i++) {
                var f = block.fields().get(i);
                fields.add(new UniformFieldReflection(f.name(), f.type(), size + block.offsetBytes(i), f.sizeBytes()));
            }
            size = Math.addExact(size, block.sizeBytes());
        }
        for (var t : module.textures())
            resources.add(new ResourceBindingReflection(t.name(),
                    ResourceKind.SAMPLED_IMAGE, t.set(), t.binding(), t.hlslRegister()));
        for (var s : module.samplers())
            resources.add(new ResourceBindingReflection(s.name(),
                    ResourceKind.SAMPLER, s.set(), s.binding(), s.hlslRegister()));
        if (entry.stage() == ShaderStage.VERTEX) {
            int offset = 0;
            for (var input : entry.inputs()) {
                if (input.builtIn() != null)
                    continue;
                attributes.add(new VertexAttributeReflection(input.semanticName(), input.semanticIndex(),
                        input.location(), input.type(), offset, input.perInstance()));
                offset += input.type().componentCount() * 4;
            }
        }
        return new ShaderEntryReflection(entry.name(), java.util.Objects.requireNonNull(entry.stage()),
                size, fields, resources, attributes);
    }
}
