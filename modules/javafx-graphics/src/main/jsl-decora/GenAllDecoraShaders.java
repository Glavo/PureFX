/*
 * Copyright (c) 2021, 2026, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

import com.sun.scenario.effect.compiler.JSLC.JSLCInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Collectors;

public class GenAllDecoraShaders {
    public static void main(String[] args) throws Exception {
        var options = new JSLCInfo();
        options.parseAllArgs(args);
        String[] command = Arrays.copyOf(args, args.length + 2);
        command[args.length] = "-all";
        for (String name : new String[] {
                "ColorAdjust", "Brightpass", "SepiaTone", "PerspectiveTransform", "DisplacementMap", "InvertMask"
        }) {
            command[args.length + 1] = name;
            CompileJSL.main(command);
        }
        command[args.length + 1] = "Blend";
        CompileBlend.main(command);
        command[args.length + 1] = "PhongLighting";
        CompilePhong.main(command);
        command[args.length] = "-hw";
        for (String name : new String[] { "LinearConvolve", "LinearConvolveShadow" }) {
            command[args.length + 1] = name;
            CompileLinearConvolve.main(command);
        }
        CompileBoxBlur.main(args);
        command[args.length] = "-all";
        CompileZoomRadialBlur.main(Arrays.copyOf(command, args.length + 1));
        command[args.length] = "-gpu";
        command[args.length + 1] = "GaussianBlur";
        CompileGaussian.main(command);
        writePeerFactory(Path.of(options.outDir));
    }

    private static String peerCases(Path directory, String prefix) throws IOException {
        try (var files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString())
                    .filter(file -> file.startsWith(prefix) && file.endsWith("Peer.java"))
                    .sorted()
                    .map(file -> file.substring(prefix.length(), file.length() - "Peer.java".length()))
                    .map(name -> "                case \"" + name + "\": return new " + prefix + name
                            + "Peer(context, renderer, id);")
                    .collect(Collectors.joining("\n"));
        }
    }

    private static void writePeerFactory(Path output) throws IOException {
        Path impl = output.resolve("com/sun/scenario/effect/impl");
        Path target = output.resolve("org/glavo/purefx/internal/prism/GeneratedEffectPeers.java");
        Files.createDirectories(target.getParent());
        Files.writeString(target, """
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

                package org.glavo.purefx.internal.prism;

                import com.sun.scenario.effect.FilterContext;
                import com.sun.scenario.effect.impl.EffectPeer;
                import com.sun.scenario.effect.impl.Renderer;
                import com.sun.scenario.effect.impl.prism.ps.*;
                import com.sun.scenario.effect.impl.sw.java.*;

                public final class GeneratedEffectPeers {
                    public static final int MAX_COMPILED_KERNEL_SIZE = %d;

                    private GeneratedEffectPeers() {
                    }

                    public static EffectPeer<?> software(FilterContext context, Renderer renderer, String id) {
                        return (EffectPeer<?>) Software.create(context, renderer, id);
                    }

                    public static EffectPeer<?> shader(FilterContext context, Renderer renderer, String name, String id) {
                        return (EffectPeer<?>) Shader.create(context, renderer, name, id);
                    }

                    private static final class Software {
                        private static Object create(FilterContext context, Renderer renderer, String id) {
                            switch (id) {
                %s
                                default: return null;
                            }
                        }
                    }

                    private static final class Shader {
                        private static Object create(FilterContext context, Renderer renderer, String name, String id) {
                            switch (name) {
                %s
                                default: return null;
                            }
                        }
                    }
                }
                """.formatted(CompileLinearConvolve.MAX_COMPILED_KERNEL_SIZE,
                        peerCases(impl.resolve("sw/java"), "JSW"),
                        peerCases(impl.resolve("prism/ps"), "PPS")));
    }
}
