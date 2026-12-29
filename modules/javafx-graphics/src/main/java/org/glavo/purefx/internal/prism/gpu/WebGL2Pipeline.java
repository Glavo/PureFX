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

package org.glavo.purefx.internal.prism.gpu;

import com.sun.glass.ui.Screen;
import com.sun.prism.ResourceFactory;
import com.sun.prism.impl.PrismSettings;
import org.glavo.purefx.internal.glass.PurePlatformRegistry;
import org.glavo.purefx.internal.prism.sw.SWResourceFactory;

/// The browser advertises its capabilities after Prism initialization.
public final class WebGL2Pipeline extends GPUPipeline {
    private volatile boolean selected;
    private volatile boolean software;
    private SWResourceFactory fallback;

    public WebGL2Pipeline() {
        super("webgl2", ShaderType.GLSL);
    }

    @Override
    public boolean init() {
        return "web".equals(PurePlatformRegistry.resolvePlatform(System.getProperty("glass.platform"))) && super.init();
    }

    public boolean select(boolean webgl) {
        // Existing scene peers can retain render targets from the selected factory.
        if (selected)
            return software || webgl;
        if (!webgl) {
            if (!PrismSettings.tryOrder.contains("sw"))
                return false;
            System.getLogger("org.glavo.purefx.web").log(System.Logger.Level.INFO,
                    "WebGL 2 unavailable, switching to software rendering");
            software = true;
        }
        selected = true;
        return true;
    }

    public boolean selected() {
        return selected;
    }

    @Override
    public boolean supportsShaderType(ShaderType type) {
        return !software && super.supportsShaderType(type);
    }

    @Override
    public boolean supportsShaderModel(ShaderModel model) {
        return !software && super.supportsShaderModel(model);
    }

    @Override
    public boolean isHardwareAccelerated() {
        return !software;
    }

    @Override
    public boolean isVsyncSupported() {
        // Browser and software fallback presents are non-blocking; Quantum's pulse timer paces frames.
        return false;
    }

    @Override
    public String getBackendName() {
        return software ? "sw" : super.getBackendName();
    }

    @Override
    public synchronized ResourceFactory getResourceFactory(Screen screen) {
        if (!software)
            return super.getResourceFactory(screen);
        if (fallback == null)
            fallback = new SWResourceFactory(screen);
        return fallback;
    }

    @Override
    public void dispose() {
        if (fallback != null)
            fallback.dispose();
        super.dispose();
    }
}
