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
import com.sun.prism.GraphicsPipeline;
import com.sun.prism.impl.PrismSettings;
import org.glavo.purefx.internal.prism.hal.PureGpuDevice;
import org.glavo.purefx.internal.prism.hal.PureGpuHalProvider;

import java.util.HashMap;
import java.util.List;

/// One render thread and one resource namespace across all windows on this device.
public final class PureGpuPipeline extends GraphicsPipeline {
    private final String backend;
    private PureGpuDevice device;
    private PureGpuResourceFactory factory;

    public PureGpuPipeline(String backend) {
        this.backend = backend;
    }

    @Override public boolean init() {
        device = PureGpuHalProvider.open(backend, null);
        var info = device.info();
        if (PrismSettings.verbose) System.out.println("Prism GPU adapter: " + info);
        var details = new HashMap<String, Object>();
        details.put("adapter", info);
        setDeviceDetails(details);
        return true;
    }

    @Override public int getAdapterOrdinal(Screen screen) { return 0; }

    @Override public synchronized PureGpuResourceFactory getResourceFactory(Screen screen) {
        if (factory == null) factory = new PureGpuResourceFactory(screen, device);
        return factory;
    }

    @Override public PureGpuResourceFactory getDefaultResourceFactory(List<Screen> screens) {
        return getResourceFactory(Screen.getMainScreen());
    }

    @Override public boolean is3DSupported() { return device.info().supports3D(); }
    @Override public boolean isMSAASupported() { return device.info().maxSamples() >= 2; }
    @Override public boolean isVsyncSupported() { return true; }
    public String backend() { return backend; }
    @Override public boolean supportsShaderType(ShaderType type) {
        return type == switch (backend) {
            case "d3d11" -> ShaderType.HLSL;
            case "vk" -> ShaderType.SPIRV;
            case "mtl" -> ShaderType.MSL;
            default -> ShaderType.GLSL;
        };
    }
    @Override public boolean supportsShaderModel(ShaderModel model) { return model == ShaderModel.SM3; }

    @Override public void dispose() {
        try {
            if (factory != null) factory.dispose();
        } finally {
            try {
                if (device != null) device.close();
            } finally {
                device = null;
                factory = null;
                super.dispose();
            }
        }
    }
}
