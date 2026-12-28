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

import com.sun.javafx.PlatformUtil;
import com.sun.prism.GraphicsPipeline;
import org.glavo.purefx.internal.glass.PurePlatformRegistry;
import org.glavo.purefx.internal.prism.gpu.D3D11Pipeline;
import org.glavo.purefx.internal.prism.gpu.GLPipeline;
import org.glavo.purefx.internal.prism.gpu.GLESPipeline;
import org.glavo.purefx.internal.prism.gpu.MetalPipeline;
import org.glavo.purefx.internal.prism.gpu.VulkanPipeline;
import org.glavo.purefx.internal.prism.gpu.WebGL2Pipeline;
import org.glavo.purefx.internal.prism.sw.SWPipeline;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public final class PurePipelineRegistry {
    private PurePipelineRegistry() {}

    public static List<String> order(String override) {
        String platform = PurePlatformRegistry.resolvePlatform(System.getProperty("glass.platform"));
        return order(platform, PurePlatformRegistry.pointerSize(), override);
    }

    public static List<String> order(String platform, long pointerSize, String override) {
        if (override != null) {
            boolean embedded = PlatformUtil.isEmbedded() || PlatformUtil.isAndroid() || PlatformUtil.isIOS();
            return parseOrder(override, embedded, Boolean.getBoolean("prism.verbose"));
        }
        return switch (PurePlatformRegistry.normalize(platform)) {
            case "win32" -> pointerSize == 4 ? List.of("gl", "d3d11", "sw") : List.of("d3d11", "gl", "sw");
            case "xdg" -> List.of("vk", "gl", "gles", "sw");
            case "macos" -> List.of("mtl", "gl", "sw");
            case "web" -> List.of("webgl2", "sw");
            default -> List.of("sw");
        };
    }

    /// Expands aliases in place. An explicit order never inherits the host defaults.
    public static List<String> parseOrder(String override, boolean embedded, boolean verbose) {
        var names = new LinkedHashSet<String>();
        for (String token : override.split(",")) {
            String name = token.strip().toLowerCase(Locale.ROOT);
            if (name.isEmpty())
                continue;
            List<String> targets = switch (name) {
                case "d3d11", "vk", "mtl", "gl", "gles", "webgl2", "sw" -> List.of(name);
                case "d3d" -> List.of("d3d11");
                case "vulkan" -> List.of("vk");
                case "metal" -> List.of("mtl");
                case "opengl" -> List.of("gl");
                case "es2" -> embedded ? List.of("gles") : List.of("gl", "gles");
                case "j2d" -> {
                    System.err.println(
                            "WARNING: Ignoring the obsolete prism-j2d pipeline. Use -Dprism.order=sw instead.");
                    yield List.of();
                }
                default -> {
                    if (verbose)
                        System.out.println("Ignoring unknown Prism pipeline: " + name);
                    yield List.of();
                }
            };
            if (verbose && !targets.isEmpty() && !name.equals(targets.getFirst())) {
                System.out.println("Prism pipeline alias: " + name + " -> " + String.join(", ", targets));
            }
            names.addAll(targets);
        }
        return List.copyOf(names);
    }

    public static GraphicsPipeline create(String name) {
        return switch (name) {
            case "sw" -> new SWPipeline();
            case "d3d11" -> new D3D11Pipeline();
            case "vk" -> new VulkanPipeline();
            case "mtl" -> new MetalPipeline();
            case "gl" -> new GLPipeline();
            case "gles" -> new GLESPipeline();
            case "webgl2" -> new WebGL2Pipeline();
            default -> null;
        };
    }
}
