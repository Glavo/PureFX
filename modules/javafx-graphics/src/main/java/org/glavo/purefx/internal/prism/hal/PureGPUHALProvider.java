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
import org.glavo.purefx.internal.prism.hal.d3d11.D3D11GPUHALProvider;
import org.glavo.purefx.internal.prism.hal.gl.GLGPUHALProvider;
import org.glavo.purefx.internal.prism.hal.metal.MetalGPUHALProvider;
import org.glavo.purefx.internal.prism.hal.vulkan.VulkanGPUHALProvider;

import java.util.ServiceLoader;

public interface PureGPUHALProvider {
    boolean supports(String name);

    PureGPUDevice createDevice(String name, NativeHandleCapability target);

    static PureGPUDevice open(String name, NativeHandleCapability target) {
        for (var provider : ServiceLoader.load(PureGPUHALProvider.class)) {
            if (provider.supports(name))
                return provider.createDevice(name, target);
        }
        PureGPUHALProvider provider = switch (name) {
            case "gl", "gles" -> new GLGPUHALProvider();
            case "vk" -> new VulkanGPUHALProvider();
            case "d3d11" -> new D3D11GPUHALProvider();
            case "mtl" -> new MetalGPUHALProvider();
            default -> throw new UnsupportedOperationException("No GPU provider for " + name);
        };
        return provider.createDevice(name, target);
    }
}
