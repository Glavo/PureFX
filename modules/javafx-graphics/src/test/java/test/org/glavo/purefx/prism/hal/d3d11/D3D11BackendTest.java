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

import org.glavo.purefx.internal.ffi.win32.WindowsABI;
import org.glavo.purefx.internal.prism.hal.HALPipelineState;
import org.glavo.purefx.internal.prism.hal.HALTexture;
import org.glavo.purefx.internal.prism.hal.d3d11.Call;
import org.glavo.purefx.internal.prism.hal.d3d11.D3D11GPUHALProvider;
import org.glavo.purefx.internal.prism.hal.d3d11.D3D11Shim;
import org.glavo.purefx.internal.prism.hal.d3d11.D3D11SwapchainDesc;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class D3D11BackendTest {
    @Test
    void nativeContractsDoNotRequireADriver() {
        var provider = new D3D11GPUHALProvider();
        assertTrue(provider.supports("d3d11"));
        assertFalse(provider.supports("gl"));
        assertThrows(UnsupportedOperationException.class, () -> provider.createDevice("gl", null));
        assertEquals(10, Call.D3D11CreateDevice.signature().argumentLayouts().size());
        assertEquals(ADDRESS.byteSize(), Call.CreateInputLayout.signature().argumentLayouts().get(4).byteSize());
        assertEquals(ADDRESS.byteSize(), Call.CreateVertexShader.signature().argumentLayouts().get(2).byteSize());
        assertEquals(ADDRESS.byteSize(), Call.CreatePixelShader.signature().argumentLayouts().get(2).byteSize());
        assertEquals(ADDRESS.byteSize(), Call.GetBufferSize.signature().returnLayout().orElseThrow().byteSize());
        assertFalse(D3D11Shim.isResizeBuffersResolved());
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
    void optimizationFlagsParseAndFallback() {
        assertEquals(1 << 15, D3D11Shim.optimizationFlags(null));
        assertEquals(1 << 15, D3D11Shim.optimizationFlags(""));
        assertEquals(1 << 15, D3D11Shim.optimizationFlags("invalid"));
        assertEquals(1 << 2, D3D11Shim.optimizationFlags("skip"));
        assertEquals(1 << 2, D3D11Shim.optimizationFlags("SKIP"));
        assertEquals(1 << 14, D3D11Shim.optimizationFlags("0"));
        assertEquals(0, D3D11Shim.optimizationFlags("1"));
        assertEquals((1 << 14) | (1 << 15), D3D11Shim.optimizationFlags("2"));
        assertEquals(1 << 15, D3D11Shim.optimizationFlags("3"));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void defaultAndJavafxCacheDirLocations(@TempDir Path cacheRoot) {
        String previousDir = System.getProperty("purefx.d3d11.shaderCacheDir");
        String previousCache = System.getProperty("purefx.d3d11.shaderCache");
        String previousJavafxCache = System.getProperty("javafx.cachedir");
        String previousOptLevel = System.getProperty("purefx.d3d11.shaderOptLevel");
        try {
            System.clearProperty("purefx.d3d11.shaderCacheDir");
            System.clearProperty("javafx.cachedir");
            System.clearProperty("purefx.d3d11.shaderOptLevel");
            System.setProperty("purefx.d3d11.shaderCache", "true");
            Path defaultPath = D3D11Shim.shaderCacheFile("PrismVertex", true, null);
            assumeTrue(defaultPath != null);
            assertEquals(Path.of(System.getProperty("user.home"), ".openjfx", "purefx", "cache", "dxbc"),
                    defaultPath.getParent());

            System.setProperty("javafx.cachedir", cacheRoot.toString());
            Path overriddenPath = D3D11Shim.shaderCacheFile("PrismVertex", true, null);
            assertNotNull(overriddenPath);
            assertEquals(cacheRoot.resolve("purefx").resolve("dxbc"), overriddenPath.getParent());
        } finally {
            restoreProperty("purefx.d3d11.shaderCacheDir", previousDir);
            restoreProperty("purefx.d3d11.shaderCache", previousCache);
            restoreProperty("javafx.cachedir", previousJavafxCache);
            restoreProperty("purefx.d3d11.shaderOptLevel", previousOptLevel);
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void shaderCacheHitServesCachedBytesWithoutCompiling(@TempDir Path cacheDir) throws IOException {
        String previousDir = System.getProperty("purefx.d3d11.shaderCacheDir");
        String previousCache = System.getProperty("purefx.d3d11.shaderCache");
        String previousOptLevel = System.getProperty("purefx.d3d11.shaderOptLevel");
        try {
            System.setProperty("purefx.d3d11.shaderCacheDir", cacheDir.toString());
            System.setProperty("purefx.d3d11.shaderCache", "true");
            System.clearProperty("purefx.d3d11.shaderOptLevel");
            Path cachePath = D3D11Shim.shaderCacheFile("PrismVertex", true, null);
            assumeTrue(cachePath != null);
            byte[] synthetic = new byte[36];
            ByteBuffer.wrap(synthetic).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(0, 0x43425844)
                    .putInt(24, synthetic.length)
                    .putLong(28, 0x5055524546584348L);
            Files.createDirectories(cachePath.getParent());
            Files.write(cachePath, synthetic);
            assertArrayEquals(synthetic, D3D11Shim.shader("PrismVertex", true));
        } finally {
            restoreProperty("purefx.d3d11.shaderCacheDir", previousDir);
            restoreProperty("purefx.d3d11.shaderCache", previousCache);
            restoreProperty("purefx.d3d11.shaderOptLevel", previousOptLevel);
        }
    }

    private static void restoreProperty(String key, @Nullable String value) {
        if (value == null)
            System.clearProperty(key);
        else
            System.setProperty(key, value);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void compilerProbeDoesNotResolveUnrelatedHandles() {
        assumeTrue(WindowsABI.isSupported());
        D3D11Shim.compilerAvailable();
        assertFalse(D3D11Shim.isResizeBuffersResolved());
        if (!"true".equals(System.getenv("PUREFX_TEST_D3D11"))) {
            assertFalse(D3D11Shim.isD3D11Loaded());
            assertFalse(D3D11Shim.isComIntPPPPResolved());
            assertFalse(D3D11Shim.isCompileResolved());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_D3D11", matches = "true")
    void reusesPrewarmedSolidColorAndClosesCleanly() {
        try (var device = new D3D11GPUHALProvider().createDevice("d3d11", null)) {
            assertTrue(D3D11Shim.hasPrewarmedSolidColor(device));
            try (var first = device.createPipeline("PrismVertex", "Solid_Color", HALPipelineState.Layout.QUAD);
                    var second = device.createPipeline("PrismVertex", "Solid_Color", HALPipelineState.Layout.QUAD)) {
                assertFalse(D3D11Shim.hasPrewarmedSolidColor(device));
                assertNotSame(first, second);
            }
        }
        try (var unused = new D3D11GPUHALProvider().createDevice("d3d11", null)) {
            assertTrue(D3D11Shim.hasPrewarmedSolidColor(unused));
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
                var source = device.createTexture(HALTexture.Format.BGRA8, 8, 8, true, device.info().maxSamples());
                var dest = device.createTexture(HALTexture.Format.RGBA8, 4, 4, true, 1)) {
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

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_D3D11", matches = "true")
    void oversizedHeapUploadUsesTransientStaging() {
        int width = 512;
        int height = 256;
        int stride = width * 4;
        var input = ByteBuffer.allocate(stride * height).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                input.putInt((y * width + x) * 4, 0xff000000 | (y << 8) | (x & 0xff));
            }
        }
        try (var device = new D3D11GPUHALProvider().createDevice("d3d11", null);
                var texture = device.createTexture(HALTexture.Format.BGRA8, width, height, false, 1)) {
            texture.upload(0, 0, width, height, input, stride);
            assertTrue(D3D11Shim.stagingCapacity(device) <= 256L * 1024);
            var output = ByteBuffer.allocate(stride * height).order(ByteOrder.LITTLE_ENDIAN);
            device.encoder().readback(texture, 0, 0, width, height, output, stride);
            for (int i = 0; i < width * height; i++) {
                assertEquals(input.getInt(i * 4), output.getInt(i * 4));
            }
        }
    }
}
