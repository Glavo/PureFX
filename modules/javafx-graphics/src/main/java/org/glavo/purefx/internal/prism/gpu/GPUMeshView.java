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

package org.glavo.purefx.internal.prism.gpu;

import com.sun.javafx.geom.transform.GeneralTransform3D;
import com.sun.prism.Graphics;
import com.sun.prism.Material;
import com.sun.prism.MeshView;
import org.glavo.purefx.internal.prism.hal.HALPipelineState.Cull;
import org.glavo.purefx.internal.prism.hal.HALPipelineState.Layout;
import org.glavo.purefx.internal.prism.shader.PureShaderCatalog;
import org.glavo.purefx.internal.prism.shader.PureShaderLayout;

import java.nio.ByteBuffer;

final class GPUMeshView implements MeshView {
    private static final PureShaderLayout[] PHONG_SHADERS = new PureShaderLayout[64];
    private final GPUContext context;
    private final GPUMesh mesh;
    private final GeneralTransform3D matrix = new GeneralTransform3D();
    private final ByteBuffer vertex = GPUContext.bytes(192);
    private final ByteBuffer fragment = GPUContext.bytes(304);
    private int enabled;
    private GPUPhongMaterial material;
    private Cull cull = Cull.BACK;
    private boolean wireframe, disposed;

    GPUMeshView(GPUContext context, GPUMesh mesh) {
        this.context = context;
        this.mesh = mesh;
    }

    @Override
    public void setCullingMode(int mode) {
        cull = mode == CULL_BACK ? Cull.BACK : mode == CULL_FRONT ? Cull.FRONT : Cull.NONE;
    }

    @Override
    public void setWireframe(boolean value) {
        wireframe = value;
    }

    @Override
    public void setMaterial(Material material) {
        this.material = (GPUPhongMaterial) material;
    }

    private void vector(int index, float x, float y, float z, float w) {
        int offset = index * 16;
        fragment.putFloat(offset, x).putFloat(offset + 4, y).putFloat(offset + 8, z).putFloat(offset + 12, w);
    }

    @Override
    public void setAmbientLight(float r, float g, float b) {
        vector(2, r, g, b, 1);
    }

    @Override
    public void setLight(int index, float x, float y, float z, float r, float g, float b, float w,
            float ca, float la, float qa, float attenuated, float range,
            float dirX, float dirY, float dirZ, float inner, float outer, float falloff) {
        if (index < 0 || index >= 3)
            return;
        if (w == 0)
            enabled &= ~(1 << index);
        else
            enabled |= 1 << index;
        int base = 4 + index * 5;
        vector(base, x, y, z, attenuated);
        vector(base + 1, r, g, b, w);
        vector(base + 2, ca, la, qa, range);
        vector(base + 3, dirX, dirY, dirZ, 0);
        vector(base + 4, (float) Math.cos(Math.toRadians(inner)), (float) Math.cos(Math.toRadians(outer)), falloff, 0);
    }

    @Override
    public void render(Graphics graphics) {
        context.flushVertexBuffer();
        context.updateClipRect(graphics.getClipRectNoClone());
        var transform = graphics.getTransformNoClone();
        context.world.setIdentity().scale(1 / graphics.getPixelScaleFactorX(), 1 / graphics.getPixelScaleFactorY(), 1)
                .mul(transform);
        GPUContext.matrix(vertex, 0, matrix.set(context.projection).mul(transform), false);
        GPUContext.matrix(vertex, 64, context.world, false);
        if (context.world.determinant() == 0)
            return;
        GPUContext.matrix(vertex, 128, matrix.set(context.world).invert(), true);
        var eye = context.eye;
        vector(3, (float) eye.x, (float) eye.y, (float) eye.z, 1);
        try {
            material.lockTextureMaps();
            float[] diffuse = material.diffuse;
            fragment.putFloat(0, diffuse[0]).putFloat(4, diffuse[1])
                    .putFloat(8, diffuse[2]).putFloat(12, diffuse[3]);
            if (material.specularSet || (material.mask & 2) != 0) {
                float[] specular = material.specular;
                fragment.putFloat(16, specular[0]).putFloat(20, specular[1])
                        .putFloat(24, specular[2]).putFloat(28, specular[3]);
            } else {
                vector(1, 0, 0, 0, 1);
            }
            int count = Integer.SIZE - Integer.numberOfLeadingZeros(enabled);
            int mask = material.mask;
            PureShaderLayout shader;
            if (count >= 0 && count < 4 && mask >= 0 && mask < 16) {
                int slot = (count << 4) | mask;
                shader = PHONG_SHADERS[slot];
                if (shader == null)
                    PHONG_SHADERS[slot] = shader = PureShaderCatalog.get("Phong" + count + "_" + mask);
            } else {
                shader = PureShaderCatalog.get("Phong" + count + "_" + mask);
            }
            context.bind(shader, Layout.MESH, vertex, fragment, material.textures, cull, wireframe);
            mesh.draw();
        } finally {
            material.unlockTextureMaps();
        }
    }

    @Override
    public boolean isValid() {
        return !disposed && mesh.isValid();
    }

    @Override
    public void dispose() {
        disposed = true;
    }
}
