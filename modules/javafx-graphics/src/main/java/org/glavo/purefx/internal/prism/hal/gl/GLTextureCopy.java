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

package org.glavo.purefx.internal.prism.hal.gl;

import org.glavo.purefx.internal.prism.hal.HALPipelineState;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;

import static org.glavo.purefx.internal.prism.hal.HALBuffer.Kind.*;
import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;

/// Draws a textured quad when framebuffer blits are unavailable or cannot target multisample storage.
final class GLTextureCopy {
    private static final String VERTEX_SOURCE = """
            #version 300 es
            layout(location=0) in vec3 position;
            layout(location=2) in vec2 uv;
            out vec2 coord;
            void main() {
                gl_Position = vec4(position, 1.0);
                coord = uv;
            }
            """;
    private static final String FRAGMENT = """
            #version 300 es
            precision highp float;
            in vec2 coord;
            uniform highp sampler2D sourceImage;
            out vec4 pixel;
            void main() {
                pixel = texture(sourceImage, coord);
            }
            """;

    private static final String LEGACY_VERTEX = """
            attribute vec3 a0;
            attribute vec2 a2;
            varying vec2 coord;
            void main() {
                gl_Position = vec4(a0, 1.0);
                coord = a2;
            }
            """;
    private static final String LEGACY_FRAGMENT = """
            varying vec2 coord;
            uniform sampler2D sourceImage;
            void main() {
                gl_FragColor = texture2D(sourceImage, coord);
            }
            """;

    private final GLDevice device;
    private final GLPipelineState program;
    private final GLBuffer vertices;
    private final GLBuffer indices;
    private final ByteBuffer data = ByteBuffer.allocateDirect(4 * 32).order(ByteOrder.nativeOrder());

    GLTextureCopy(GLDevice device) {
        this.device = device;
        var names = new ArrayList<>(Collections.nCopies(device.transferUnit, ""));
        names.add("sourceImage");
        String vertex = VERTEX_SOURCE;
        String fragment = FRAGMENT;
        if (!device.gl.profile.hasGL3()) {
            String header = device.info.gles() ? "#version 100\n#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
                    + "precision highp float;\n#else\nprecision mediump float;\n#endif\n" : "#version 120\n";
            vertex = header + LEGACY_VERTEX;
            fragment = header + LEGACY_FRAGMENT;
        }
        program = (GLPipelineState) device.createPipeline(vertex, fragment, HALPipelineState.Layout.QUAD, names);
        vertices = (GLBuffer) device.createBuffer(VERTEX, data.capacity());
        indices = (GLBuffer) device.createBuffer(INDEX, 12);
        for (int index : new int[] { 0, 1, 2, 1, 3, 2 })
            data.putShort((short) index);
        indices.upload(data.flip());
    }

    void copy(GLTexture src, int framebuffer, int width, int height, int sx0, int sy0, int sx1, int sy1,
            int dx0, int dy0, int dx1, int dy1) {
        data.clear();
        for (int i = 0; i < 4; i++) {
            boolean left = (i & 1) == 0;
            boolean top = (i & 2) == 0;
            data.putFloat((left ? dx0 : dx1) * 2f / width - 1f);
            data.putFloat((top ? dy0 : dy1) * 2f / height - 1f);
            data.putFloat(0).putInt(-1);
            data.putFloat((left ? sx0 : sx1) / (float) src.width());
            data.putFloat((top ? sy0 : sy1) / (float) src.height());
            data.putLong(0);
        }
        vertices.upload(data.flip());
        var gl = device.gl;
        gl.bindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        gl.viewport(0, 0, width, height);
        gl.disable(GL_BLEND);
        gl.disable(GL_DEPTH_TEST);
        gl.disable(GL_CULL_FACE);
        gl.useProgram(program.program);
        gl.activeTexture(GL_TEXTURE0 + device.transferUnit);
        gl.bindTexture(GL_TEXTURE_2D, src.name);
        if (gl.profile.modern) {
            gl.bindSampler(device.transferUnit, device.samplers[0]);
        } else {
            src.sampling(false, false);
            if (!device.info.gles())
                gl.polygonMode(GL_FRONT_AND_BACK, GL_FILL);
        }
        device.encoder.bindGeometry(program.layout(), vertices.handle(device, VERTEX), indices.handle(device, INDEX));
        gl.drawElements(GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, 0);
        gl.bindTexture(GL_TEXTURE_2D, 0);
    }
}
