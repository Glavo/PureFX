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

package org.glavo.purefx.internal.prism.sw;

import com.sun.glass.ui.Screen;
import com.sun.prism.GraphicsPipeline;
import java.util.HashMap;
import java.util.List;

public final class SWPipeline extends GraphicsPipeline {
    private final HashMap<Screen, PureSWResourceFactory> factories = new HashMap<>();

    @Override
    public boolean init() {
        setDeviceDetails(new HashMap<>());
        return true;
    }

    @Override
    public int getAdapterOrdinal(Screen screen) {
        return Screen.getScreens().indexOf(screen);
    }

    @Override
    public synchronized PureSWResourceFactory getResourceFactory(Screen screen) {
        return factories.computeIfAbsent(screen, PureSWResourceFactory::new);
    }

    @Override
    public PureSWResourceFactory getDefaultResourceFactory(List<Screen> screens) {
        return getResourceFactory(Screen.getMainScreen());
    }

    @Override
    public String getBackendName() {
        return "sw";
    }

    @Override
    public boolean isHardwareAccelerated() {
        return false;
    }

    @Override
    public boolean is3DSupported() {
        return true;
    }

    @Override
    public boolean isVsyncSupported() {
        return false;
    }

    @Override
    public boolean isUploading() {
        return true;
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
    public synchronized void dispose() {
        for (var factory : factories.values())
            factory.dispose();
        factories.clear();
        super.dispose();
    }
}
