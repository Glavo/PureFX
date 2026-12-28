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

package test.org.glavo.purefx.prism.hal.d3d11;

import org.glavo.purefx.internal.prism.hal.PureGPUTexture;
import org.glavo.purefx.internal.prism.hal.d3d11.Call;
import org.glavo.purefx.internal.prism.hal.d3d11.D3D11GPUHALProvider;
import org.glavo.purefx.internal.prism.hal.d3d11.D3D11SwapchainDesc;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;

class D3D11BackendTest {
    @Test
    void nativeContractsDoNotRequireADriver() {
        var provider = new D3D11GPUHALProvider();
        assertTrue(provider.supports("d3d11"));
        assertFalse(provider.supports("gl"));
        assertThrows(UnsupportedOperationException.class, () -> provider.createDevice("gl", null));
        assertEquals(10, Call.D3D11CreateDevice.signature().argumentLayouts().size());
        var compiler = Call.D3DCompile.signature().argumentLayouts();
        assertEquals(11, compiler.size());
        assertEquals(ADDRESS.byteSize(), compiler.get(1).byteSize());
        assertEquals(JAVA_BYTE, Call.ClearDepthStencilView.signature().argumentLayouts().getLast());
        try (var arena = Arena.ofConfined()) {
            for (var mode : D3D11SwapchainDesc.values()) {
                var desc = mode.build(arena, 100, 80, 123, false);
                assertEquals(100, desc.get(JAVA_INT, 0));
                assertEquals(80, desc.get(JAVA_INT, 4));
                if (mode == D3D11SwapchainDesc.DISCARD) {
                    assertEquals(1, desc.get(JAVA_INT, 40));
                    assertEquals(123, desc.get(ADDRESS, ADDRESS.byteSize() == 8 ? 48 : 44).address());
                } else {
                    assertEquals(48, desc.byteSize());
                    assertEquals(2, desc.get(JAVA_INT, 28));
                    assertEquals(mode == D3D11SwapchainDesc.FLIP_DISCARD ? 4 : 3, desc.get(JAVA_INT, 36));
                }
            }
        }
    }

    @Test
    void positionFollowsVaryingsInBothD3DSignatures() {
        for (String name : PureShaderCatalog.names()) {
            var source = PureShaderCatalog.get(name).source("hlsl5");
            int position = source.indexOf(": SV_Position;");
            if (name.endsWith("Vertex"))
                assertTrue(position > 0, name);
            if (position < 0)
                continue;
            int start = source.lastIndexOf("struct ", position);
            int end = source.indexOf("};", position);
            assertFalse(source.substring(position, end).contains(": TEXCOORD"), name);
            if (name.endsWith("Vertex"))
                assertTrue(source.substring(start, position).contains(": TEXCOORD0;"), name);
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_D3D11", matches = "true")
    void resolvesScissoredColorAndReadsPaddedBGRARows() {
        try (var device = new D3D11GPUHALProvider().createDevice("d3d11", null);
                var source = device.createTexture(PureGPUTexture.Format.BGRA8, 8, 8, true, device.info().maxSamples());
                var dest = device.createTexture(PureGPUTexture.Format.RGBA8, 4, 4, true, 1)) {
            var encoder = device.encoder();
            encoder.beginRenderPass(source, true);
            encoder.clear(1, 0, 0, 1, true);
            encoder.scissor(0, 0, 8, 4);
            encoder.clear(0, 1, 0, 1, true);
            encoder.endRenderPass();
            encoder.blit(source, dest, 0, 0, 8, 8, 0, 0, 4, 4);
            encoder.sync();
            var pixels = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN).position(4);
            encoder.readback(dest, 0, 0, 4, 4, pixels, 20);
            assertEquals(4, pixels.position());
            for (int row = 0; row < 4; row++) {
                assertEquals(0, pixels.getInt(row * 20));
                for (int column = 1; column <= 4; column++) {
                    assertEquals(row < 2 ? 0xff00ff00 : 0xffff0000, pixels.getInt(row * 20 + column * 4));
                }
            }
            assertThrows(IllegalArgumentException.class, () -> encoder.readback(dest, 0, 0, 4, 4, pixels, 15));
        }
    }
}
