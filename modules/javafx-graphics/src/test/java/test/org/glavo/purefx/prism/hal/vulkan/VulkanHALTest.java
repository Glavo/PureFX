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

package test.org.glavo.purefx.prism.hal.vulkan;

import org.glavo.purefx.internal.prism.hal.HALProvider;
import org.glavo.purefx.internal.prism.hal.vulkan.VkCall;
import org.glavo.purefx.internal.prism.hal.vulkan.VulkanGPUHALProvider;
import org.glavo.purefx.internal.prism.hal.vulkan.VulkanShim;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.glavo.purefx.internal.prism.hal.HALTexture.Format.BGRA8;
import static org.junit.jupiter.api.Assertions.*;

class VulkanHALTest {
    @Test
    void discoveryAndMetadataDoNotRequireAnInstalledDriver() {
        var provider = new VulkanGPUHALProvider();
        assertTrue(provider.supports("vk"));
        assertFalse(provider.supports("gl"));
        assertThrows(UnsupportedOperationException.class, () -> provider.createDevice("gl", null));
        var signatures = VkCall.metadata().lines().filter(line -> line.contains("\"returnType\"")).toList();
        assertFalse(signatures.isEmpty());
        assertEquals(signatures.size(), signatures.stream().distinct().count());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_VK", matches = "true")
    void ordersOverlappingAtlasUploadsAcrossSubmissions() {
        try (var device = HALProvider.open("vk", null);
                var texture = device.createTexture(BGRA8, 4, 2, false, 1)) {
            var pixel = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
            var result = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
            texture.upload(0, 0, 1, 1, pixel.putInt(0, 0xff0000ff), 4);
            device.encoder().sync();
            texture.upload(1, 0, 1, 1, pixel.putInt(0, 0xffff0000), 4);
            texture.upload(0, 1, 1, 1, pixel.putInt(0, 0xffffffff), 4);
            texture.upload(0, 0, 1, 1, pixel.putInt(0, 0xff00ff00), 4);
            device.encoder().readback(texture, 0, 0, 4, 2, result, 16);
            assertEquals(0xff00ff00, result.getInt(0));
            assertEquals(0xffff0000, result.getInt(4));
            assertEquals(0xffffffff, result.getInt(16));
            assertEquals(0, result.getInt(20));
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_VK", matches = "true")
    void preservesScissoredClearsAcrossTransfersAndTargetChanges() {
        try (var device = HALProvider.open("vk", null);
                var first = device.createTexture(BGRA8, 8, 8, true, 1);
                var second = device.createTexture(BGRA8, 8, 8, true, 1)) {
            var encoder = device.encoder();
            var pixels = ByteBuffer.allocate(8 * 32).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < 6; i++) {
                encoder.beginRenderPass(first, false);
                encoder.clear(0, 0, 1, 1, false);
                encoder.scissor(i, 0, 1, 8);
                encoder.clear(1, 0, 0, 1, false);
                encoder.endRenderPass();
                encoder.blit(first, second, 0, 0, 8, 8, 0, 0, 8, 8);
                encoder.beginRenderPass(second, false);
                encoder.scissor(0, 0, 8, 1);
                encoder.clear(0, 1, 0, 1, false);
                encoder.endRenderPass();
                encoder.readback(second, 0, 0, 8, 8, pixels, 32);
                assertEquals(0xff00ff00, pixels.getInt(i * 4));
                assertEquals(0xffff0000, pixels.getInt(32 + i * 4));
                assertEquals(0xff0000ff, pixels.getInt(32 + (i + 1) * 4));
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_VK", matches = "true")
    void preservesContentAcrossPassesAndResolvesWithPaddedRows() {
        try (var device = HALProvider.open("vk", null)) {
            var encoder = device.encoder();
            for (int samples : List.of(1, device.info().maxSamples())) {
                try (var target = device.createTexture(BGRA8, 8, 8, true, samples);
                        var copy = device.createTexture(BGRA8, 8, 8, true, 1)) {
                    encoder.beginRenderPass(target, true);
                    encoder.clear(0, 0, 1, 1, true);
                    encoder.scissor(0, 0, 8, 4);
                    encoder.clear(1, 0, 0, 1, true);
                    encoder.endRenderPass();
                    encoder.blit(target, copy, 0, 0, 8, 8, 0, 0, 8, 8);
                    encoder.blit(copy, target, 0, 0, 8, 8, 0, 0, 8, 8);
                    var bytes = ByteBuffer.allocate(8 * 40).order(ByteOrder.LITTLE_ENDIAN);
                    encoder.readback(target, 0, 0, 8, 8, bytes, 40);
                    for (int y = 0; y < 8; y++) {
                        for (int x = 0; x < 8; x++) {
                            assertEquals(y < 4 ? 0xffff0000 : 0xff0000ff, bytes.getInt(40 * y + 4 * x));
                        }
                        assertEquals(0L, bytes.getLong(40 * y + 32));
                    }
                }
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_VK", matches = "true")
    void sequentialDevicesShareStaticHoldersWithoutStatePollution() {
        int[] expected = {0xffff0000, 0xff00ff00};
        for (int pass = 0; pass < 2; pass++) {
            try (var device = HALProvider.open("vk", null);
                    var target = device.createTexture(BGRA8, 4, 4, true, 1)) {
                var encoder = device.encoder();
                encoder.beginRenderPass(target, false);
                encoder.clear(pass == 0 ? 1 : 0, pass == 1 ? 1 : 0, 0, 1, false);
                encoder.endRenderPass();
                var pixels = ByteBuffer.allocate(4 * 16).order(ByteOrder.LITTLE_ENDIAN);
                encoder.readback(target, 0, 0, 4, 4, pixels, 16);
                for (int i = 0; i < 16; i++) {
                    assertEquals(expected[pass], pixels.getInt(i * 4));
                }
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_VK", matches = "true")
    void oversizedTextureUploadUsesDeferredBufferWithoutGrowingResidentRing() {
        int width = 1024;
        int height = 512;
        int stride = width * 4;
        var small = ByteBuffer.allocate(16 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 16; i++) {
            small.putInt(i * 4, 0xff112233 + i);
        }
        var smallAlt = ByteBuffer.allocate(16 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 16; i++) {
            smallAlt.putInt(i * 4, 0xff445566 + i);
        }
        var large = ByteBuffer.allocate(stride * height).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                large.putInt((y * width + x) * 4, 0xff000000 | (y << 8) | (x & 0xff));
            }
        }
        try (var device = HALProvider.open("vk", null);
                var smallA = device.createTexture(BGRA8, 4, 4, false, 1);
                var big = device.createTexture(BGRA8, width, height, false, 1);
                var smallB = device.createTexture(BGRA8, 4, 4, false, 1)) {
            smallA.upload(0, 0, 4, 4, small, 16);
            big.upload(0, 0, width, height, large, stride);
            smallB.upload(0, 0, 4, 4, smallAlt, 16);
            assertTrue(VulkanShim.maxResidentRingBytes(device) <= 512L * 1024);
            var outSmall = ByteBuffer.allocate(16 * 4).order(ByteOrder.LITTLE_ENDIAN);
            var outLarge = ByteBuffer.allocate(stride * height).order(ByteOrder.LITTLE_ENDIAN);
            var encoder = device.encoder();
            encoder.readback(smallA, 0, 0, 4, 4, outSmall, 16);
            for (int i = 0; i < 16; i++) {
                assertEquals(small.getInt(i * 4), outSmall.getInt(i * 4));
            }
            encoder.readback(smallB, 0, 0, 4, 4, outSmall, 16);
            for (int i = 0; i < 16; i++) {
                assertEquals(smallAlt.getInt(i * 4), outSmall.getInt(i * 4));
            }
            encoder.readback(big, 0, 0, width, height, outLarge, stride);
            for (int y : new int[] { 0, 127, 255, 511 }) {
                for (int x : new int[] { 0, 255, 512, 1023 }) {
                    int idx = (y * width + x) * 4;
                    assertEquals(large.getInt(idx), outLarge.getInt(idx));
                }
            }
            assertTrue(VulkanShim.maxResidentRingBytes(device) <= 512L * 1024);
        }
    }
}
