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
import com.sun.prism.ResourceFactory;
import com.sun.prism.impl.PrismSettings;
import org.glavo.purefx.internal.prism.hal.HALDevice;
import org.glavo.purefx.internal.prism.hal.HALProvider;

import java.util.HashMap;
import java.util.List;

/// One render thread and one resource namespace across all windows on this device.
public abstract sealed class GPUPipeline extends GraphicsPipeline
        permits D3D11Pipeline, VulkanPipeline, MetalPipeline, GLPipeline, GLESPipeline, WebGL2Pipeline {
    private final String backend;
    private final ShaderType shaderType;
    private HALDevice device;
    private GPUResourceFactory factory;

    GPUPipeline(String backend, ShaderType shaderType) {
        this.backend = backend;
        this.shaderType = shaderType;
    }

    @Override
    public boolean init() {
        device = HALProvider.open(backend, null);
        var info = device.info();
        if (PrismSettings.verbose)
            System.out.println("Prism GPU adapter: " + info);
        var details = new HashMap<String, Object>();
        details.put("adapter", info);
        setDeviceDetails(details);
        return true;
    }

    @Override
    public int getAdapterOrdinal(Screen screen) {
        return 0;
    }

    @Override
    public synchronized ResourceFactory getResourceFactory(Screen screen) {
        if (factory == null)
            factory = new GPUResourceFactory(screen, device);
        return factory;
    }

    @Override
    public ResourceFactory getDefaultResourceFactory(List<Screen> screens) {
        return getResourceFactory(Screen.getMainScreen());
    }

    @Override
    public boolean is3DSupported() {
        return device.supports3D();
    }

    @Override
    public boolean isMSAASupported() {
        return device.info().maxSamples() >= 2;
    }

    @Override
    public boolean isVsyncSupported() {
        return true;
    }

    @Override
    public String getBackendName() {
        return backend;
    }

    @Override
    public boolean isHardwareAccelerated() {
        return true;
    }

    public final String backend() {
        return getBackendName();
    }

    @Override
    public boolean supportsShaderType(ShaderType type) {
        return type == shaderType;
    }

    @Override
    public boolean supportsShaderModel(ShaderModel model) {
        return model == ShaderModel.SM3 && device.supportsShaderEffects();
    }

    @Override
    public void dispose() {
        try {
            if (factory != null)
                factory.dispose();
        } finally {
            try {
                if (device != null)
                    device.close();
            } finally {
                device = null;
                factory = null;
                super.dispose();
            }
        }
    }
}
