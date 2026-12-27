/*
 * Copyright (c) 2011, 2020, Oracle and/or its affiliates. All rights reserved.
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

package com.sun.scenario.effect.impl.prism;

import com.sun.glass.ui.Screen;
import com.sun.prism.GraphicsPipeline;
import com.sun.prism.GraphicsPipeline.ShaderModel;
import com.sun.prism.RTTexture;
import com.sun.scenario.effect.FilterContext;
import com.sun.scenario.effect.impl.Renderer;
import com.sun.scenario.effect.impl.EffectPeer;
import com.sun.scenario.effect.impl.prism.ps.PPSRenderer;
import com.sun.scenario.effect.impl.prism.sw.PSWRenderer;

public abstract class PrRenderer extends Renderer {
    public abstract PrDrawable createDrawable(RTTexture rtt);

    public static Renderer createRenderer(FilterContext context) {
        if (!(context instanceof PrFilterContext prism) || !(context.getReferent() instanceof Screen)) {
            return null;
        }
        GraphicsPipeline pipeline = GraphicsPipeline.getPipeline();
        if (pipeline == null) {
            return null;
        }
        return !prism.isForceSoftware() && pipeline.supportsShaderModel(ShaderModel.SM3)
                ? PPSRenderer.createRenderer(context)
                : PSWRenderer.createRenderer(context);
    }

    @Override
    protected final EffectPeer<?> createPeer(FilterContext context, String name, int unrollCount) {
        return switch (name) {
            case "Crop" -> new PrCropPeer(context, this, name);
            case "Flood" -> new PrFloodPeer(context, this, name);
            case "Merge" -> this instanceof PSWRenderer
                    ? createPlatformPeer(context, name, unrollCount)
                    : new PrMergePeer(context, this, name);
            case "Reflection" -> new PrReflectionPeer(context, this, name);
            default -> createPlatformPeer(context, name, unrollCount);
        };
    }

    protected abstract EffectPeer<?> createPlatformPeer(FilterContext context, String name, int unrollCount);
}
