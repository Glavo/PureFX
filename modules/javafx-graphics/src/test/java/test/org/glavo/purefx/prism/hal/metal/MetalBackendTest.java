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

package test.org.glavo.purefx.prism.hal.metal;

import org.glavo.purefx.internal.prism.hal.PureGPUPipelineState;
import org.glavo.purefx.internal.prism.hal.PureGPUTexture;
import org.glavo.purefx.internal.prism.hal.metal.MetalCalls;
import org.glavo.purefx.internal.prism.hal.metal.MetalGPUHALProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.GroupLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MetalBackendTest {
    @Test
    void metalDescriptorsIncludeByValueArguments() {
        var signatures = MetalCalls.downcalls();
        assertEquals(10, signatures.stream().distinct().count());
        var sizes = signatures.stream().flatMap(fd -> fd.argumentLayouts().stream())
                .filter(GroupLayout.class::isInstance).map(layout -> layout.byteSize()).sorted().toList();
        assertEquals(List.of(24L, 24L, 24L, 24L, 32L, 32L, 48L), sizes);
        assertEquals(2, signatures.stream().filter(fd -> fd.argumentLayouts().size() == 11).count());
        assertTrue(signatures.stream().map(FunctionDescriptor::argumentLayouts).anyMatch(List::isEmpty));
        var provider = new MetalGPUHALProvider();
        assertTrue(provider.supports("mtl"));
        assertFalse(provider.supports("gl"));
        assertThrows(UnsupportedOperationException.class, () -> provider.createDevice("gl", null));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_METAL", matches = "true")
    void clearsAndCopiesSubregions() {
        try (var device = new MetalGPUHALProvider().createDevice("mtl", null);
                var program = device.createPipeline("PrismVertex", "Solid_Color", PureGPUPipelineState.Layout.QUAD);
                var first = device.createTexture(PureGPUTexture.Format.BGRA8, 8, 8, true, device.info().maxSamples());
                var second = device.createTexture(PureGPUTexture.Format.BGRA8, 4, 4, true, 1)) {
            assertEquals(PureGPUPipelineState.Layout.QUAD, program.layout());
            var encoder = device.encoder();
            encoder.beginRenderPass(first, true);
            encoder.clear(0, 1, 0, 1, true);
            encoder.scissor(0, 0, 8, 4);
            encoder.clear(1, 0, 0, 1, true);
            encoder.endRenderPass();
            encoder.blit(first, second, 0, 0, 8, 8, 0, 0, 4, 4);
            var pixels = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
            encoder.readback(second, 0, 0, 4, 4, pixels, 16);
            for (int i = 0; i < 16; i++)
                assertEquals(i < 8 ? 0xffff0000 : 0xff00ff00, pixels.getInt(i * 4));
        }
    }
}
