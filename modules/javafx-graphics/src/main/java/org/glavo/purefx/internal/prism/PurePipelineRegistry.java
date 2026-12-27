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

import com.sun.prism.GraphicsPipeline;
import org.glavo.purefx.internal.prism.gpu.PureGpuPipeline;
import org.glavo.purefx.internal.prism.sw.PureSWPipeline;
import org.glavo.purefx.internal.glass.PurePlatformRegistry;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class PurePipelineRegistry {
    private PurePipelineRegistry() {
    }

    public static List<String> order(String override) {
        String platform = System.getProperty("glass.platform", PurePlatformRegistry.defaultPlatform());
        return order(platform.toLowerCase(Locale.ROOT), PurePlatformRegistry.pointerSize(), override);
    }

    public static List<String> order(String platform, long pointerSize, String override) {
        if (override == null) {
            return switch (platform) {
                case "win32" -> pointerSize == 4 ? List.of("gl", "d3d11", "sw") : List.of("d3d11", "vk", "gl", "sw");
                case "xdg" -> List.of("vk", "gl", "gles", "sw");
                case "macos" -> List.of("mtl", "gl", "sw");
                default -> List.of("sw");
            };
        }
        var names = new java.util.ArrayList<>(Arrays.stream(override.split(","))
                .map(String::strip).filter(name -> !name.isEmpty())
                .map(name -> name.toLowerCase(Locale.ROOT)).distinct().toList());
        if (names.size() == 1 && List.of("d3d11", "vk", "mtl").contains(names.getFirst())) names.add("gl");
        if (!names.contains("sw") && (names.contains("gl") || names.contains("gles")
                || names.contains("d3d11") || names.contains("vk") || names.contains("mtl"))) names.add("sw");
        return List.copyOf(names);
    }

    public static GraphicsPipeline create(String name) {
        return switch (name) {
            case "sw" -> new PureSWPipeline();
            case "gl", "gles", "d3d11", "vk", "mtl" -> new PureGpuPipeline(name);
            default -> null;
        };
    }
}
