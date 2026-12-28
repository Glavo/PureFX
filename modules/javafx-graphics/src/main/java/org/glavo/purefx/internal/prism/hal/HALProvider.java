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

public interface HALProvider {
    boolean supports(String name);

    HALDevice createDevice(String name, NativeHandleCapability target);

    static HALDevice open(String name, NativeHandleCapability target) {
        boolean serviceFirst = Boolean.getBoolean("purefx.hal.serviceProvidersFirst");
        if (serviceFirst) {
            var external = findExternal(name);
            if (external != null)
                return external.createDevice(name, target);
        }
        HALProvider builtin = switch (name) {
            case "gl", "gles" -> new GLGPUHALProvider();
            case "webgl2" -> new org.glavo.purefx.internal.prism.hal.webgl2.WebGL2Provider();
            case "vk" -> new VulkanGPUHALProvider();
            case "d3d11" -> new D3D11GPUHALProvider();
            case "mtl" -> new MetalGPUHALProvider();
            default -> null;
        };
        if (builtin != null)
            return builtin.createDevice(name, target);
        if (!serviceFirst) {
            var external = findExternal(name);
            if (external != null)
                return external.createDevice(name, target);
        }
        throw new UnsupportedOperationException("No GPU provider for " + name);
    }

    private static HALProvider findExternal(String name) {
        for (var provider : ServiceLoader.load(HALProvider.class)) {
            if (provider.supports(name))
                return provider;
        }
        return null;
    }
}
