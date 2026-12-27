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

public final class PurePipelineRegistry {
    private PurePipelineRegistry() {
    }

    public static GraphicsPipeline create(String name) {
        return switch (name) {
            case "sw" -> new PureSWPipeline();
            case "gl", "gles", "d3d11", "vk", "mtl" -> new PureGpuPipeline(name);
            default -> null;
        };
    }
}
