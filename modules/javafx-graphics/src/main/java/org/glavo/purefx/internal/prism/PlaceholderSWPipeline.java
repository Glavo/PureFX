package org.glavo.purefx.internal.prism;

import com.sun.prism.null3d.NULL3DPipeline;

/** Supplies inert resources for headless startup until the software rasterizer is available. */
final class PlaceholderSWPipeline extends NULL3DPipeline {
    @Override
    public boolean is3DSupported() {
        return false;
    }

    @Override
    public boolean isMSAASupported() {
        return false;
    }

    @Override
    public boolean supportsShaderType(ShaderType type) {
        return false;
    }

    @Override
    public boolean supportsShaderModel(ShaderModel model) {
        return false;
    }

    @Override
    public boolean isEffectSupported() {
        return false;
    }
}
