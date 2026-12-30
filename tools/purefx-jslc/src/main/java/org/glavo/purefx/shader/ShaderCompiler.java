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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static java.nio.charset.StandardCharsets.UTF_8;

/// Compiles the complete set in a stable order and embeds layout data in Java switch tables.
public final class ShaderCompiler {
    private static final String PACKAGE = "org/glavo/purefx/internal/prism/shader";
    private final Set<String> fields = new TreeSet<>();
    private final Path resources;
    private final Path java;
    private final Map<String, String> layouts = new TreeMap<>();

    private ShaderCompiler(Path directory) throws IOException {
        java = Files.createDirectories(directory.resolve("java").resolve(PACKAGE));
        resources = Files.createDirectories(directory.resolve("resources").resolve(PACKAGE));
    }

    public static void main(String[] args) throws Exception {
        var compiler = new ShaderCompiler(Path.of(args[0]));
        for (int i = 1; i < args.length; i++) {
            try (var paths = Files.list(Path.of(args[i]))) {
                for (var file : paths.filter(p -> p.toString().endsWith(".jsl")).sorted().toList()) {
                    String name = file.getFileName().toString().replaceFirst("[.]jsl$", "");
                    try (var in = Files.newInputStream(file)) {
                        compiler.emit(JSLToIRLowerer.lower(name, JSLC.getParserInfo(in).program));
                    } catch (Exception failure) {
                        throw new IllegalArgumentException("Cannot compile " + file, failure);
                    }
                }
            }
        }
        compiler.emit(PrismShaders.vertex(false));
        compiler.emit(PrismShaders.vertex(true));
        for (int lights = 0; lights <= 3; lights++) {
            for (int maps = 0; maps < 16; maps++) {
                compiler.emit(PrismShaders.phong(lights, maps));
            }
        }
        compiler.finish();
    }

    private void emit(ShaderModule module) throws IOException {
        String name = module.name();
        var entry = module.functions().stream().filter(f -> f.stage() != null).findFirst().orElseThrow();
        var reflection = ShaderEntryReflection.of(module, entry);
        var samplers = new ArrayList<String>();
        for (var tex : module.textures()) {
            while (samplers.size() <= tex.hlslRegister())
                samplers.add("");
            samplers.set(tex.hlslRegister(), tex.name());
        }
        var offset = new StringBuilder();
        for (var field : reflection.uniforms()) {
            fields.add(field.name());
            offset.append("                case PureShaderLayout.ID_").append(field.name()).append(" -> ")
                    .append(field.offsetBytes()).append(";\n");
        }
        String lookup = offset.isEmpty() ? "_ -> -1"
                : "key -> switch (key) {\n" + offset + "                default -> -1;\n            }";
        String samplerList = samplers.stream().map(s -> "\"" + s + "\"").collect(Collectors.joining(", "));
        String code = "new PureShaderLayout(\"" + name + "\", " + reflection.uniformSizeBytes()
                + ", List.of(" + samplerList + "), " + lookup + ")";
        if (layouts.putIfAbsent(name, code) != null)
            throw new IllegalArgumentException("Duplicate shader " + name);

        String fn = entry.name();
        byte[] spirv = SPIRVEmitter.emit(module, fn);
        SPIRVVerifier.verifyEntry(spirv, fn, entry.stage());
        Files.write(resources.resolve(name + ".spv"), spirv);
        Files.writeString(resources.resolve(name + ".hlsl5"), HLSLEmitter.emit(module, fn));
        Files.writeString(resources.resolve(name + ".msl"), MSLEmitter.emit(module, fn));
        Files.writeString(resources.resolve(name + ".glsl330"), GLSLEmitter.emit(module, fn, GLSLProfile.GLSL_330));
        Files.writeString(resources.resolve(name + ".glsl140"), GLSLEmitter.emit(module, fn, GLSLProfile.GLSL_140));
        Files.writeString(resources.resolve(name + ".glsl120"), GLSLEmitter.emit(module, fn, GLSLProfile.GLSL_120));
        Files.writeString(resources.resolve(name + ".essl100"), GLSLEmitter.emit(module, fn, GLSLProfile.ESSL_100));
        Files.writeString(resources.resolve(name + ".essl300"), GLSLEmitter.emit(module, fn, GLSLProfile.ESSL_300));
    }

    private void finish() throws IOException {
        String names = layouts.keySet().stream().map(n -> "\"" + n + "\"")
                .collect(Collectors.joining(",\n            "));
        StringBuilder cases = new StringBuilder();
        layouts.forEach((name, code) -> cases.append("            case \"").append(name).append("\" -> ")
                .append(code).append(";\n"));
        var identifiers = new StringBuilder();
        var keys = new StringBuilder();
        int id = 0;
        for (var field : fields) {
            identifiers.append("    public static final int ID_").append(field).append(" = ").append(id++)
                    .append(";\n");
            keys.append("            case \"").append(field).append("\" -> ID_").append(field).append(";\n");
        }
        for (String name : List.of("PureShaderLayout", "PureShaderCatalog")) {
            try (var stream = ShaderCompiler.class.getResourceAsStream(name + ".template")) {
                String text = new String(Objects.requireNonNull(stream).readAllBytes(), UTF_8);
                Files.writeString(java.resolve(name + ".java"), text.replace("$cases", cases)
                        .replace("$names", names).replace("$ids", identifiers).replace("$keys", keys));
            }
        }
    }
}
