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

package test.org.glavo.purefx.prism.hal;

import org.glavo.purefx.internal.prism.hal.*;
import org.glavo.purefx.internal.prism.hal.gl.GLBindings;
import org.glavo.purefx.internal.prism.hal.gl.GLBindingsShim;
import org.glavo.purefx.internal.prism.hal.gl.ProgramBinaryCache;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.glavo.purefx.internal.prism.hal.HALPipelineState.*;
import static org.junit.jupiter.api.Assertions.*;

class GPUHALTest {
    @Test
    void selectsShaderProfilesFromTheActualDriverVersion() {
        assertEquals("glsl120", GLBindingsShim.shaderProfile("2.1 Mesa", false));
        assertEquals("glsl120", GLBindingsShim.shaderProfile("3.0", false));
        assertEquals("glsl140", GLBindingsShim.shaderProfile("3.1", false));
        assertEquals("glsl140", GLBindingsShim.shaderProfile("3.2 Core Profile", false));
        assertEquals("glsl330", GLBindingsShim.shaderProfile("3.3 (Core Profile) Mesa", false));
        assertEquals("glsl330", GLBindingsShim.shaderProfile("4.6 NVIDIA", false));
        assertEquals("essl100", GLBindingsShim.shaderProfile("OpenGL ES 2.0 Mesa", true));
        assertEquals("essl300", GLBindingsShim.shaderProfile("OpenGL ES 3.2", true));
        for (var version : List.of("1.5", "2.0", "OpenGL ES 2.0", "unknown"))
            assertThrows(UnsupportedOperationException.class, () -> GLBindingsShim.shaderProfile(version, false));
        for (var version : List.of("OpenGL ES 1.1", "OpenGL ES-CM 1.1", "3.3"))
            assertThrows(UnsupportedOperationException.class, () -> GLBindingsShim.shaderProfile(version, true));
    }

    @Test
    void validatesProvidersAndBufferLayout() {
        assertEquals(ValueLayout.ADDRESS.byteSize(), GLBindings.bufferLayout().byteSize());
        assertThrows(UnsupportedOperationException.class, () -> HALProvider.open("missing", null));
        var prevFirst = System.getProperty("purefx.hal.serviceProvidersFirst");
        try {
            System.setProperty("purefx.hal.serviceProvidersFirst", "true");
            assertThrows(UnsupportedOperationException.class, () -> HALProvider.open("missing", null));
        } finally {
            if (prevFirst == null)
                System.clearProperty("purefx.hal.serviceProvidersFirst");
            else
                System.setProperty("purefx.hal.serviceProvidersFirst", prevFirst);
        }
    }

    @Test
    void glBindingsValidateRequiredAndOptionalSymbolsEagerly() {
        var fake = MemorySegment.ofAddress(1);
        var missingRequired = assertThrows(UnsupportedOperationException.class,
                () -> GLBindingsShim.bindUnverified(name -> name.equals("glBindBuffer") ? MemorySegment.NULL : fake,
                        false));
        assertTrue(missingRequired.getMessage().contains("glBindBuffer"));

        assertThrows(UnsupportedOperationException.class,
                () -> GLBindingsShim.bindUnverified(name -> name.equals("glPolygonMode") ? MemorySegment.NULL : fake,
                        false));
        var gles = GLBindingsShim.bindUnverified(name -> name.equals("glPolygonMode") ? MemorySegment.NULL : fake,
                true);
        assertTrue(GLBindingsShim.hasProgramBinarySymbols(gles));

        var all = GLBindingsShim.bindUnverified(_ -> fake, false);
        assertTrue(GLBindingsShim.hasProgramBinarySymbols(all));

        for (String optional : Set.of("glGetProgramBinary", "glProgramBinary", "glProgramParameteri")) {
            var partial = GLBindingsShim.bindUnverified(name -> name.equals(optional) ? MemorySegment.NULL : fake,
                    false);
            assertFalse(GLBindingsShim.hasProgramBinarySymbols(partial), optional);
        }
    }

    @Test
    void resourcesDrainInReverseOrderEvenAfterErrors() {
        var tracker = new ResourceLifecycleTracker();
        var order = new ArrayList<Integer>();
        tracker.track(() -> order.add(1));
        var released = tracker.track(() -> order.add(2));
        tracker.release(released);
        tracker.track(() -> {
            throw new IllegalStateException("test");
        });
        tracker.track(() -> order.add(3));
        assertThrows(IllegalStateException.class, tracker::close);
        tracker.close();
        assertEquals(List.of(3, 1), order);
        assertThrows(IllegalStateException.class, tracker::checkOpen);
    }

    @Test
    void binaryCacheIsDriverSpecificAndDiscardsDamagedFiles(@TempDir Path directory) throws Exception {
        var cache = new ProgramBinaryCache("gl", "example", "3.3", directory);
        String key = cache.programKey("QUAD", "vertex", "fragment");
        assertNotEquals(key, new ProgramBinaryCache("gles", "example", "3.3", directory)
                .programKey("QUAD", "vertex", "fragment"));
        assertNotEquals(key, cache.programKey("QUAD", "vertex", "other"));
        byte[] data = { 1, 2, 3, 4 };
        cache.save(key, 123, data);
        var binary = assertDoesNotThrow(() -> cache.load(key));
        assertNotNull(binary);
        assertEquals(123, binary.format());
        assertArrayEquals(data, binary.bytes());
        Files.write(directory.resolve(key), data);
        assertNull(cache.load(key));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_GL", matches = "gl|gles")
    void linksEveryPackagedProgram() {
        try (var device = HALProvider.open(System.getenv("PUREFX_TEST_GL"), null)) {
            String expected = System.getenv("PUREFX_TEST_GL_PROFILE");
            if (expected != null)
                assertEquals(expected, device.shaderProfile(), device.info().version());
            for (String name : PureShaderCatalog.names()) {
                if (name.endsWith("Vertex"))
                    continue;
                boolean phong = name.matches("Phong[0-3]_[0-9]+");
                var layout = phong ? Layout.MESH : Layout.QUAD;
                try (var pipeline = device.createPipeline(phong ? "PhongVertex" : "PrismVertex", name, layout)) {
                    assertEquals(layout, pipeline.layout(), name);
                } catch (RuntimeException failure) {
                    throw new AssertionError("Failed to link " + name, failure);
                }
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_GL", matches = "gl|gles")
    void texturedIndexedDrawAndMultisampleResolve() {
        try (var device = HALProvider.open(System.getenv("PUREFX_TEST_GL"), null)) {
            render(device, 1);
            if (device.info().maxSamples() >= 4)
                render(device, 4);
        }
    }

    private static void render(HALDevice device, int samples) {
        var encoder = device.encoder();
        var image = device.createTexture(HALTexture.Format.BGRA8, 8, 8, true, samples);
        var copy = device.createTexture(HALTexture.Format.BGRA8, 8, 8, true, 1);
        encoder.beginRenderPass(image, true);
        encoder.clear(0, 0, 1, 1, true);
        encoder.scissor(0, 0, 4, 8);
        var vertices = device.createBuffer(HALBuffer.Kind.VERTEX, 128);
        var indices = device.createBuffer(HALBuffer.Kind.INDEX, 12);
        var transform = device.createBuffer(HALBuffer.Kind.UNIFORM, 64);
        var content = device.createBuffer(HALBuffer.Kind.UNIFORM, 16);
        var texture = device.createTexture(HALTexture.Format.BGRA8, 1, 2, false, 1);
        texture.upload(0, 0, 1, 2, ByteBuffer.wrap(new byte[] { 0, 0, -1, -1, 0, 0, 0, 0, 0, 0, -1, -1 }), 8);

        var data = ByteBuffer.allocate(128).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 4; i++) {
            data.putFloat((i & 1) * 2 - 1).putFloat((i & 2) - 1).putFloat(0).putInt(-1);
            data.putFloat(0.5f).putFloat(0.5f).putLong(0);
        }
        vertices.upload(data.flip());
        var indexData = ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder());
        for (int index : new int[] { 0, 1, 2, 1, 3, 2 })
            indexData.putShort((short) index);
        indices.upload(indexData.flip());
        var uniform = ByteBuffer.allocate(64).order(ByteOrder.nativeOrder());
        for (int i = 0; i < 16; i++)
            uniform.putFloat(i % 5 == 0 ? 1 : 0);
        transform.upload(uniform.flip());
        uniform.clear().putFloat(0.5f).putFloat(0.5f).putFloat(0).putFloat(0);
        content.upload(uniform.flip());

        try (var state = device.createPipeline("PrismVertex", "AlphaOne_ImagePattern", Layout.QUAD)) {
            encoder.bindPipeline(state, Blend.SRC_OVER, true, Cull.NONE, false);
            encoder.bindTexture(0, texture, true, false);
            encoder.bindUniform(0, transform);
            encoder.bindUniform(1, content);
            encoder.drawIndexed(vertices, indices, 0, 6, false);
        }
        encoder.endRenderPass();
        encoder.blit(image, copy, 0, 0, 8, 8, 0, 0, 8, 8);
        // Copy into a multisampled target, then resolve again during readback.
        encoder.beginRenderPass(image, true);
        encoder.clear(0, 0, 0, 0, true);
        encoder.blit(copy, image, 0, 0, 8, 8, 0, 0, 8, 8);
        encoder.endRenderPass();
        var pixels = ByteBuffer.allocate(7 * 40 + 32).order(ByteOrder.LITTLE_ENDIAN);
        encoder.readback(image, 0, 0, 8, 8, pixels, 40);
        encoder.sync();
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                assertEquals(x < 4 ? 0xffff0000 : 0xff0000ff, pixels.getInt(40 * y + 4 * x));
            }
        }
        texture.close();
        assertThrows(IllegalStateException.class, () -> encoder.bindTexture(0, texture, true, false));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PUREFX_TEST_GL", matches = "gl|gles")
    void oversizedHeapUploadAndReadbackUseTransientStaging() {
        int width = 512;
        int height = 256;
        int stride = width * 4;
        var input = ByteBuffer.allocate(stride * height).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                input.putInt((y * width + x) * 4, 0xff000000 | (y << 8) | (x & 0xff));
            }
        }
        try (var device = HALProvider.open(System.getenv("PUREFX_TEST_GL"), null);
                var texture = device.createTexture(HALTexture.Format.BGRA8, width, height, false, 1)) {
            texture.upload(0, 0, width, height, input, stride);
            var output = ByteBuffer.allocate(stride * height).order(ByteOrder.LITTLE_ENDIAN);
            device.encoder().readback(texture, 0, 0, width, height, output, stride);
            for (int i = 0; i < width * height; i++) {
                assertEquals(input.getInt(i * 4), output.getInt(i * 4));
            }
        }
    }
}
