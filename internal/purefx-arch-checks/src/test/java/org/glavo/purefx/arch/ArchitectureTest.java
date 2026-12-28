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

package org.glavo.purefx.arch;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.attribute.ModuleAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.constant.ModuleDesc;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.jar.JarFile;

import static java.lang.constant.ConstantDescs.*;
import static org.junit.jupiter.api.Assertions.*;

class ArchitectureTest {
    private static final ClassFile CLASS_FILE = ClassFile.of();
    private static final String BACKEND = "org.glavo.purefx.internal.glass.Probe";
    private static final ClassDesc SERVICES = ClassDesc.of("java.util.ServiceLoader");

    @Test
    void publishedModules() throws IOException {
        var modules = new HashSet<String>();
        var failures = new TreeSet<String>();
        for (var path : System.getProperty("purefx.jars").split(File.pathSeparator)) {
            try (var jar = new JarFile(path, false)) {
                String module = null;
                int classes = 0;
                for (var entry : jar.stream().filter(e -> e.getName().endsWith(".class")).toList()) {
                    try (var input = jar.getInputStream(entry)) {
                        var model = CLASS_FILE.parse(input.readAllBytes());
                        if (entry.getName().equals("module-info.class")) {
                            module = model.findAttribute(Attributes.module()).orElseThrow().moduleName().name()
                                    .stringValue();
                        } else {
                            classes++;
                        }
                        for (var violation : BytecodeChecks.violations(model)) {
                            failures.add(entry.getName() + " -> " + violation);
                        }
                    }
                }
                assertTrue(classes > 0, "Missing classes in " + path);
                assertNotNull(module, "Missing module descriptor in " + path);
                assertTrue(modules.add(module), "Duplicate module in " + path);
            }
        }
        assertEquals(Set.of("javafx.base", "javafx.graphics", "javafx.controls", "javafx.fxml", "javafx.swing",
                "javafx.web", "jdk.jsobject",
                "javafx.media", "javafx.swt", "jfx.incubator.input", "jfx.incubator.richtext"), modules);
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    private static Set<String> probe(String name, Consumer<CodeBuilder> body) {
        return BytecodeChecks.violations(CLASS_FILE.parse(CLASS_FILE.build(ClassDesc.of(name),
                builder -> builder.withMethodBody("probe", MethodTypeDesc.of(CD_void), ClassFile.ACC_STATIC, code -> {
                    body.accept(code);
                    code.return_();
                }))));
    }

    @Test
    void rejectsNativeMethodsAndLoads() {
        var bytes = CLASS_FILE.build(ClassDesc.of("Probe"),
                builder -> builder.withMethod("nativeCall", MethodTypeDesc.of(CD_void), ClassFile.ACC_NATIVE, _ -> {
                }));
        assertEquals(Set.of("native method nativeCall()V"), BytecodeChecks.violations(CLASS_FILE.parse(bytes)));
        assertEquals(Set.of("java/lang/System.load", "java/lang/Runtime.loadLibrary"),
                probe(BACKEND, code -> code.ldc("file").invokestatic(ClassDesc.of("java.lang.System"),
                        "load", MethodTypeDesc.of(CD_void, CD_String))
                        .aconst_null().ldc("lib").invokevirtual(ClassDesc.of("java.lang.Runtime"),
                                "loadLibrary", MethodTypeDesc.of(CD_void, CD_String))));
    }

    @Test
    void enforcesForeignFunctionBoundary() {
        var segment = ClassDesc.of("java.lang.foreign.MemorySegment");
        Consumer<CodeBuilder> foreignCall = code -> code.ldc(ClassDesc.of("java.lang.foreign.Linker").arrayType())
                .pop().aconst_null().lconst_0().invokeinterface(segment, "reinterpret",
                        MethodTypeDesc.of(segment, CD_long))
                .pop();
        assertEquals(Set.of("java/lang/foreign/Linker", "java/lang/foreign/MemorySegment.reinterpret"),
                probe("org.glavo.purefx.internal.glassware.Probe", foreignCall));
        for (String web : List.of("glass.web", "prism.hal.webgl2"))
            assertEquals(Set.of("java/lang/foreign/Linker", "java/lang/foreign/MemorySegment.reinterpret"),
                    probe("org.glavo.purefx.internal." + web + ".Probe", foreignCall));
        assertEquals(Set.of(), probe(BACKEND, foreignCall));
        assertEquals(Set.of("java/lang/invoke/MethodHandle.invokeWithArguments"),
                probe(BACKEND,
                        code -> code.aconst_null().aconst_null().invokevirtual(CD_MethodHandle, "invokeWithArguments",
                                MethodTypeDesc.of(CD_Object, CD_Object.arrayType())).pop()));
    }

    @Test
    void rejectsUnreviewedDesktopLinkage() {
        var linker = ClassDesc.of("java.lang.foreign.Linker");
        var descriptor = ClassDesc.of("java.lang.foreign.FunctionDescriptor");
        var options = ClassDesc.of("java.lang.foreign.Linker$Option").arrayType();
        var arena = ClassDesc.of("java.lang.foreign.Arena");
        var segment = ClassDesc.of("java.lang.foreign.MemorySegment");
        assertEquals(Set.of("Unreviewed desktop downcall in probe", "Missing desktop upcall exception barrier"),
                probe(BACKEND, code -> code.aconst_null().aconst_null().aconst_null()
                        .invokeinterface(linker, "downcallHandle",
                                MethodTypeDesc.of(CD_MethodHandle, descriptor, options))
                        .pop()
                        .aconst_null().aconst_null().aconst_null().aconst_null().aconst_null()
                        .invokeinterface(linker, "upcallStub",
                                MethodTypeDesc.of(segment, CD_MethodHandle, descriptor, arena, options))
                        .pop()));
    }

    @Test
    void requiresStaticDiscovery() {
        assertEquals(Set.of("java/lang/Class.forName"), probe(BACKEND, code -> code.ldc("Example")
                .invokestatic(CD_Class, "forName", MethodTypeDesc.of(CD_Class, CD_String)).pop()));
        var load = MethodTypeDesc.of(SERVICES, CD_Class);
        assertEquals(Set.of(), probe(BACKEND, code -> code.ldc(CD_Object).invokestatic(SERVICES, "load", load).pop()));
        var loader = ClassDesc.of("java.lang.ClassLoader");
        assertEquals(Set.of(), probe(BACKEND, code -> code.ldc(CD_Object).ldc(CD_Object)
                .invokevirtual(CD_Class, "getClassLoader", MethodTypeDesc.of(loader))
                .invokestatic(SERVICES, "load", MethodTypeDesc.of(SERVICES, CD_Class, loader)).pop()));
        var dynamic = Set.of("ServiceLoader.load requires a class literal in probe");
        assertEquals(dynamic, probe(BACKEND, code -> code.aconst_null().invokestatic(SERVICES, "load", load).pop()));
        assertEquals(dynamic, probe(BACKEND, code -> {
            var literal = code.newLabel();
            var merge = code.newLabel();
            code.iconst_1().ifeq(literal).aconst_null().goto_(merge).labelBinding(literal).ldc(CD_Object)
                    .labelBinding(merge).invokestatic(SERVICES, "load", load).pop();
        }));
    }

    @Test
    void requiresOptionalDesktop() {
        for (int flags : new int[] { 0, ClassFile.ACC_STATIC_PHASE }) {
            var descriptor = ModuleAttribute.of(ModuleDesc.of("javafx.graphics"),
                    builder -> builder.requires(ModuleDesc.of("java.desktop"), flags, null));
            var model = CLASS_FILE.parse(CLASS_FILE.buildModule(descriptor));
            assertEquals(flags == ClassFile.ACC_STATIC_PHASE, BytecodeChecks.violations(model).isEmpty());
        }
    }
}
