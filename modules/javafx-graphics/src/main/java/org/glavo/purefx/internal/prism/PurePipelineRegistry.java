package org.glavo.purefx.internal.prism;

import com.sun.prism.GraphicsPipeline;

public final class PurePipelineRegistry {
    private PurePipelineRegistry() {
    }

    public static GraphicsPipeline create(String name) {
        return switch (name) {
            case "sw" -> new PlaceholderSWPipeline();
            case "d3d11", "vk", "mtl", "gl", "gles" -> null;
            default -> null;
        };
    }
}
