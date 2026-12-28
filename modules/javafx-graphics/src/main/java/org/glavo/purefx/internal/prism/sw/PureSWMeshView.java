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

package org.glavo.purefx.internal.prism.sw;

import com.sun.javafx.sg.prism.NGDefaultCamera;
import com.sun.prism.Graphics;
import com.sun.prism.Material;
import com.sun.prism.MeshView;
import org.glavo.purefx.internal.prism.sw.Software3DShader.Light;
import org.glavo.purefx.internal.prism.sw.Software3DShader.Vec;

final class PureSWMeshView implements MeshView {
    private final PureSWMesh mesh;
    private final Light[] lights = new Light[3];
    private Vec ambient = Vec.ZERO;
    private PureSWPhongMaterial material;
    private int cull = CULL_BACK;
    private boolean wireframe, disposed;

    PureSWMeshView(PureSWMesh mesh) {
        this.mesh = mesh;
    }

    @Override
    public void setCullingMode(int mode) {
        cull = mode;
    }

    @Override
    public void setWireframe(boolean value) {
        wireframe = value;
    }

    @Override
    public void setMaterial(Material value) {
        material = (PureSWPhongMaterial) value;
    }

    @Override
    public void setAmbientLight(float r, float g, float b) {
        ambient = new Vec(r, g, b);
    }

    @Override
    public void setLight(int index, float x, float y, float z, float r, float g, float b, float w,
            float ca, float la, float qa, float attenuated, float range,
            float dirX, float dirY, float dirZ, float inner, float outer, float falloff) {
        if (index < 0 || index >= lights.length)
            return;
        lights[index] = w == 0 ? null
                : new Light(new Vec(x, y, z), new Vec(r, g, b), ca, la, qa,
                        attenuated > .5f, range, new Vec(-dirX, -dirY, -dirZ).unit(), Math.cos(Math.toRadians(inner)),
                        Math.cos(Math.toRadians(outer)), falloff);
    }

    @Override
    public void render(Graphics g) {
        if (!isValid() || mesh.vertices == null || material == null || !material.isValid())
            return;
        var target = (PureSWRTTexture) g.getRenderTarget();
        int w = target.getContentWidth(), h = target.getContentHeight();
        var camera = g.getCameraNoClone();
        if (camera == null)
            return;
        if (camera instanceof NGDefaultCamera parallel)
            parallel.validate(w, h);
        var projection = camera.getProjViewTx(null);
        if (!(camera instanceof NGDefaultCamera))
            projection.scale(camera.getViewWidth() / w, camera.getViewHeight() / h, 1);
        var eye = camera.getPositionInWorld(null);
        var shader = material.shader(ambient, lights, new Vec(eye.x, eye.y, eye.z), g.getExtraAlpha());
        target.scene().draw(g, projection, mesh, shader, cull, wireframe);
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
