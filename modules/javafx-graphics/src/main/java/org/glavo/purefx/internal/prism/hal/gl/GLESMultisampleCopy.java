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

import org.glavo.purefx.internal.prism.hal.PureGPUPipelineState;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;

import static org.glavo.purefx.internal.prism.hal.PureGPUBuffer.Kind.*;
import static org.glavo.purefx.internal.prism.hal.gl.GLBindings.*;

/// GLES 3.0 only permits single-sample blit destinations. A textured quad
/// replicates a resolved pixel to all covered samples in the destination.
final class GLESMultisampleCopy {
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

    private final GLDevice device;
    private final GLPipelineState program;
    private final GLBuffer vertices;
    private final GLBuffer indices;
    private final ByteBuffer data = ByteBuffer.allocateDirect(4 * 32).order(ByteOrder.nativeOrder());

    GLESMultisampleCopy(GLDevice device) {
        this.device = device;
        var names = new ArrayList<>(Collections.nCopies(GLTexture.TRANSFER_UNIT, ""));
        names.add("sourceImage");
        program = (GLPipelineState) device.createPipeline(VERTEX_SOURCE, FRAGMENT, PureGPUPipelineState.Layout.QUAD,
                names);
        vertices = (GLBuffer) device.createBuffer(VERTEX, data.capacity());
        indices = (GLBuffer) device.createBuffer(INDEX, 12);
        for (int index : new int[] { 0, 1, 2, 1, 3, 2 })
            data.putShort((short) index);
        indices.upload(data.flip());
    }

    void copy(GLTexture src, GLTexture dst, int sx0, int sy0, int sx1, int sy1,
            int dx0, int dy0, int dx1, int dy1) {
        data.clear();
        for (int i = 0; i < 4; i++) {
            boolean left = (i & 1) == 0;
            boolean top = (i & 2) == 0;
            data.putFloat((left ? dx0 : dx1) * 2f / dst.width() - 1f);
            data.putFloat((top ? dy0 : dy1) * 2f / dst.height() - 1f);
            data.putFloat(0).putInt(-1);
            data.putFloat((left ? sx0 : sx1) / (float) src.width());
            data.putFloat((top ? sy0 : sy1) / (float) src.height());
            data.putLong(0);
        }
        vertices.upload(data.flip());
        var gl = device.gl;
        gl.bindFramebuffer(GL_FRAMEBUFFER, dst.drawFramebuffer());
        gl.viewport(0, 0, dst.width(), dst.height());
        gl.disable(GL_BLEND);
        gl.disable(GL_DEPTH_TEST);
        gl.disable(GL_CULL_FACE);
        gl.useProgram(program.program);
        gl.activeTexture(GL_TEXTURE0 + GLTexture.TRANSFER_UNIT);
        gl.bindTexture(GL_TEXTURE_2D, src.name);
        gl.bindSampler(GLTexture.TRANSFER_UNIT, device.samplers[0]);
        device.encoder.bindGeometry(program.layout(), vertices.handle(device, VERTEX), indices.handle(device, INDEX));
        gl.drawElements(GL_TRIANGLES, 6, GL_UNSIGNED_SHORT, 0);
        gl.bindTexture(GL_TEXTURE_2D, 0);
    }
}
