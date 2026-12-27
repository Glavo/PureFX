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

package org.glavo.purefx.internal.prism.hal;

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.d3d11.D3D11GpuHalProvider;
import org.glavo.purefx.internal.prism.hal.gl.GlGpuHalProvider;
import org.glavo.purefx.internal.prism.hal.metal.MetalGpuHalProvider;
import org.glavo.purefx.internal.prism.hal.vulkan.VulkanGpuHalProvider;

import java.util.ServiceLoader;

public interface PureGpuHalProvider {
    boolean supports(String name);
    PureGpuDevice createDevice(String name, NativeHandleCapability target);

    static PureGpuDevice open(String name, NativeHandleCapability target) {
        for (var provider : ServiceLoader.load(PureGpuHalProvider.class)) {
            if (provider.supports(name)) return provider.createDevice(name, target);
        }
        PureGpuHalProvider provider = switch (name) {
            case "gl", "gles" -> new GlGpuHalProvider();
            case "vk" -> new VulkanGpuHalProvider();
            case "d3d11" -> new D3D11GpuHalProvider();
            case "mtl" -> new MetalGpuHalProvider();
            default -> throw new UnsupportedOperationException("No GPU provider for " + name);
        };
        return provider.createDevice(name, target);
    }
}
