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

import java.lang.foreign.*;
import java.util.LinkedHashSet;
import java.util.stream.Collectors;
import static java.lang.foreign.ValueLayout.*;

/// Vulkan 64-bit ABI signatures shared by native dispatch and AOT metadata.
public enum VkCall {
    INSTANCE_PROC("vkGetInstanceProcAddr", "ppp"),
    CLEAR_COLOR("vkCmdClearColorImage", "vppipip"),
    CLEAR_DEPTH("vkCmdClearDepthStencilImage", "vppipip"),
    CLEAR_RECT("vkCmdClearAttachments", "vpipip"),
    BLIT("vkCmdBlitImage", "vppipiipi"),
    RESOLVE("vkCmdResolveImage", "vppipiip"),
    IMAGE_FORMAT_PROPERTIES("vkGetPhysicalDeviceImageFormatProperties", "ipiiiiip"),
    DEVICE_PROC("vkGetDeviceProcAddr", "ppp"),
    CREATE_INSTANCE("vkCreateInstance", "ippp"),
    INSTANCE_EXTENSIONS("vkEnumerateInstanceExtensionProperties", "ippp"),
    LAYERS("vkEnumerateInstanceLayerProperties", "ipp"),
    DESTROY_INSTANCE("vkDestroyInstance", "vpp"),
    PHYSICAL_DEVICES("vkEnumeratePhysicalDevices", "ippp"),
    PROPERTIES("vkGetPhysicalDeviceProperties", "vpp"),
    MEMORY_PROPERTIES("vkGetPhysicalDeviceMemoryProperties", "vpp"),
    FEATURES("vkGetPhysicalDeviceFeatures", "vpp"),
    FAMILIES("vkGetPhysicalDeviceQueueFamilyProperties", "vppp"),
    WIN_PRESENT("vkGetPhysicalDeviceWin32PresentationSupportKHR", "ipi"),
    DEVICE_EXTENSIONS("vkEnumerateDeviceExtensionProperties", "ipppp"),
    CREATE_DEVICE("vkCreateDevice", "ipppp"),
    DESTROY_DEVICE("vkDestroyDevice", "vpp"),
    GET_QUEUE("vkGetDeviceQueue", "vpiip"),
    DEVICE_IDLE("vkDeviceWaitIdle", "ip"),
    END_COMMAND_BUFFER("vkEndCommandBuffer", "ip"),
    RESET_FENCES("vkResetFences", "ipip"),
    WAIT_FENCES("vkWaitForFences", "ipipil"),
    QUEUE_SUBMIT("vkQueueSubmit", "ipipp"),
    CREATE_IMAGE("vkCreateImage", "ipppp"),
    DESTROY_IMAGE("vkDestroyImage", "vppp"),
    IMAGE_REQUIREMENTS("vkGetImageMemoryRequirements", "vppp"),
    BIND_IMAGE("vkBindImageMemory", "ipppl"),
    CREATE_VIEW("vkCreateImageView", "ipppp"),
    DESTROY_VIEW("vkDestroyImageView", "vppp"),
    CREATE_FRAMEBUFFER("vkCreateFramebuffer", "ipppp"),
    DESTROY_FRAMEBUFFER("vkDestroyFramebuffer", "vppp"),
    BARRIER("vkCmdPipelineBarrier", "vpiiiipipip"),
    UPLOAD("vkCmdCopyBufferToImage", "vpppiip"),
    READ("vkCmdCopyImageToBuffer", "vppipip"),
    COPY("vkCmdCopyImage", "vppipiip"),
    GET_MODULE_HANDLE("GetModuleHandleW", "pp"),
    CREATE_WIN32_SURFACE("vkCreateWin32SurfaceKHR", "ipppp"),
    CREATE_XCB_SURFACE("vkCreateXcbSurfaceKHR", "ipppp"),
    CREATE_WAYLAND_SURFACE("vkCreateWaylandSurfaceKHR", "ipppp"),
    CREATE_METAL_SURFACE("vkCreateMetalSurfaceEXT", "ipppp"),
    DESTROY_SURFACE("vkDestroySurfaceKHR", "vppp"),
    GET_SURFACE_SUPPORT("vkGetPhysicalDeviceSurfaceSupportKHR", "ipipp"),
    GET_SURFACE_CAPABILITIES("vkGetPhysicalDeviceSurfaceCapabilitiesKHR", "ippp"),
    GET_SURFACE_FORMATS("vkGetPhysicalDeviceSurfaceFormatsKHR", "ipppp"),
    GET_PRESENT_MODES("vkGetPhysicalDeviceSurfacePresentModesKHR", "ipppp"),
    CREATE_SWAPCHAIN("vkCreateSwapchainKHR", "ipppp"),
    DESTROY_SWAPCHAIN("vkDestroySwapchainKHR", "vppp"),
    GET_SWAPCHAIN_IMAGES("vkGetSwapchainImagesKHR", "ipppp"),
    ACQUIRE_NEXT_IMAGE("vkAcquireNextImageKHR", "ipplppp"),
    QUEUE_PRESENT("vkQueuePresentKHR", "ipp"),
    CREATE_SEMAPHORE("vkCreateSemaphore", "ipppp"),
    DESTROY_SEMAPHORE("vkDestroySemaphore", "vppp"),
    CREATE_DESCRIPTOR_SET_LAYOUT("vkCreateDescriptorSetLayout", "ipppp"),
    DESTROY_DESCRIPTOR_SET_LAYOUT("vkDestroyDescriptorSetLayout", "vppp"),
    CREATE_PIPELINE_LAYOUT("vkCreatePipelineLayout", "ipppp"),
    DESTROY_PIPELINE_LAYOUT("vkDestroyPipelineLayout", "vppp"),
    CREATE_RENDER_PASS("vkCreateRenderPass", "ipppp"),
    DESTROY_RENDER_PASS("vkDestroyRenderPass", "vppp"),
    CREATE_SAMPLER("vkCreateSampler", "ipppp"),
    DESTROY_SAMPLER("vkDestroySampler", "vppp"),
    CREATE_SHADER_MODULE("vkCreateShaderModule", "ipppp"),
    DESTROY_SHADER_MODULE("vkDestroyShaderModule", "vppp"),
    CREATE_PIPELINE_CACHE("vkCreatePipelineCache", "ipppp"),
    DESTROY_PIPELINE_CACHE("vkDestroyPipelineCache", "vppp"),
    GET_PIPELINE_CACHE_DATA("vkGetPipelineCacheData", "ipppp"),
    CREATE_GRAPHICS_PIPELINES("vkCreateGraphicsPipelines", "ippippp"),
    DESTROY_PIPELINE("vkDestroyPipeline", "vppp"),
    CREATE_BUFFER("vkCreateBuffer", "ipppp"),
    DESTROY_BUFFER("vkDestroyBuffer", "vppp"),
    GET_BUFFER_MEMORY_REQUIREMENTS("vkGetBufferMemoryRequirements", "vppp"),
    ALLOCATE_MEMORY("vkAllocateMemory", "ipppp"),
    FREE_MEMORY("vkFreeMemory", "vppp"),
    BIND_BUFFER_MEMORY("vkBindBufferMemory", "ipppl"),
    MAP_MEMORY("vkMapMemory", "ippllip"),
    UNMAP_MEMORY("vkUnmapMemory", "vpp"),
    CREATE_COMMAND_POOL("vkCreateCommandPool", "ipppp"),
    DESTROY_COMMAND_POOL("vkDestroyCommandPool", "vppp"),
    RESET_COMMAND_POOL("vkResetCommandPool", "ippi"),
    ALLOCATE_COMMAND_BUFFERS("vkAllocateCommandBuffers", "ippp"),
    CREATE_FENCE("vkCreateFence", "ipppp"),
    DESTROY_FENCE("vkDestroyFence", "vppp"),
    BEGIN_COMMAND_BUFFER("vkBeginCommandBuffer", "ipp"),
    CREATE_DESCRIPTOR_POOL("vkCreateDescriptorPool", "ipppp"),
    DESTROY_DESCRIPTOR_POOL("vkDestroyDescriptorPool", "vppp"),
    RESET_DESCRIPTOR_POOL("vkResetDescriptorPool", "ippi"),
    ALLOCATE_DESCRIPTOR_SETS("vkAllocateDescriptorSets", "ippp"),
    UPDATE_DESCRIPTOR_SETS("vkUpdateDescriptorSets", "vpipip"),
    CMD_BEGIN_RENDER_PASS("vkCmdBeginRenderPass", "vppi"),
    CMD_END_RENDER_PASS("vkCmdEndRenderPass", "vp"),
    CMD_SET_VIEWPORT("vkCmdSetViewport", "vpiip"),
    CMD_SET_SCISSOR("vkCmdSetScissor", "vpiip"),
    CMD_BIND_PIPELINE("vkCmdBindPipeline", "vpip"),
    CMD_BIND_DESCRIPTOR_SETS("vkCmdBindDescriptorSets", "vpipiipip"),
    CMD_BIND_VERTEX_BUFFERS("vkCmdBindVertexBuffers", "vpiipp"),
    CMD_BIND_INDEX_BUFFER("vkCmdBindIndexBuffer", "vppli"),
    CMD_DRAW("vkCmdDraw", "vpiiii"),
    CMD_DRAW_INDEXED("vkCmdDrawIndexed", "vpiiiii");

    /// Exported name or dispatch key.
    final String symbol;

    /// Native return and parameter layouts.
    final FunctionDescriptor signature;

    /// Decodes a compact signature, starting with the return type.
    VkCall(String symbol, String code) {
        this.symbol = symbol;
        var args = new MemoryLayout[code.length() - 1];
        for (int n = 0; n < args.length; n++)
            args[n] = layout(code.charAt(n + 1));
        signature = code.startsWith("v") ? FunctionDescriptor.ofVoid(args)
                : FunctionDescriptor.of(layout(code.charAt(0)), args);
    }

    /// Handles are pointer-sized on the supported ABIs.
    private static MemoryLayout layout(char type) {
        return switch (type) {
            case 'p' -> ADDRESS;
            case 'i' -> JAVA_INT;
            case 'l' -> JAVA_LONG;
            default -> throw new IllegalArgumentException();
        };
    }

    /// Instance extensions cannot be looked up through the device dispatch table.
    boolean instanceLevel() {
        return switch (this) {
            case INSTANCE_PROC, IMAGE_FORMAT_PROPERTIES, DEVICE_PROC, CREATE_INSTANCE, INSTANCE_EXTENSIONS, LAYERS,
                    DESTROY_INSTANCE, PHYSICAL_DEVICES, PROPERTIES, MEMORY_PROPERTIES, FEATURES,
                    FAMILIES, WIN_PRESENT, DEVICE_EXTENSIONS, CREATE_DEVICE, CREATE_WIN32_SURFACE,
                    CREATE_XCB_SURFACE, CREATE_WAYLAND_SURFACE, CREATE_METAL_SURFACE, DESTROY_SURFACE,
                    GET_SURFACE_SUPPORT, GET_SURFACE_CAPABILITIES, GET_SURFACE_FORMATS, GET_PRESENT_MODES ->
                true;
            default -> false;
        };
    }

    /// Canonical metadata generated from the actual argument layouts.
    public static String metadata() {
        var signatures = new LinkedHashSet<String>();
        for (var call : values()) {
            var type = call.signature.returnLayout().map(VkCall::type).orElse("void");
            var args = call.signature.argumentLayouts().stream().map(VkCall::type)
                    .map(t -> "\"" + t + "\"").collect(Collectors.joining(", "));
            signatures.add("      {\"returnType\": \"" + type + "\", \"parameterTypes\": [" + args + "]}");
        }
        return "{\n  \"foreign\": {\n    \"downcalls\": [\n" + String.join(",\n", signatures) + "\n    ]\n  }\n}\n";
    }

    /// Canonical C type for this ABI.
    private static String type(MemoryLayout layout) {
        if (layout.equals(ADDRESS))
            return "void*";
        if (layout.equals(JAVA_INT))
            return "int";
        if (layout.equals(JAVA_LONG))
            return "long long";
        throw new IllegalArgumentException(layout.toString());
    }
}
