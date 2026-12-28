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

package org.glavo.purefx.internal.prism.hal.vulkan;

import org.glavo.purefx.internal.glass.spi.surface.NativeHandleCapability;
import org.glavo.purefx.internal.prism.hal.PureGPUDevice;
import org.glavo.purefx.internal.prism.hal.PureGPUHALProvider;

public final class VulkanGPUHALProvider implements PureGPUHALProvider {
    @Override
    public boolean supports(String name) {
        return "vk".equals(name);
    }

    @Override
    public PureGPUDevice createDevice(String name, NativeHandleCapability target) {
        if (!supports(name))
            throw new UnsupportedOperationException(name);
        var loader = new VkLoader();
        try {
            var adapter = loader.adapters().stream()
                    .filter(a -> loader.extensions(a.physical()).contains("VK_KHR_swapchain"))
                    .max(java.util.Comparator.comparingInt(VkLoader.Adapter::rank))
                    .orElseThrow(() -> new UnsupportedOperationException(
                            "No Vulkan 1.1 graphics adapter with swapchain support"));
            return new VulkanDevice(loader, adapter);
        } catch (RuntimeException | Error failure) {
            try {
                loader.close();
            } catch (RuntimeException ex) {
                failure.addSuppressed(ex);
            }
            throw failure;
        }
    }
}
