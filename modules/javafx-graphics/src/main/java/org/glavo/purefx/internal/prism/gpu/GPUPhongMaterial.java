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

import com.sun.prism.PhongMaterial;
import com.sun.prism.Texture;
import com.sun.prism.TextureMap;

final class GPUPhongMaterial implements PhongMaterial {
    private final PureGPUResourceFactory factory;
    private final TextureMap[] maps = new TextureMap[MAX_MAP_TYPE];
    final GPUTexture[] textures = new GPUTexture[MAX_MAP_TYPE];
    final float[] diffuse = { 1, 1, 1, 1 };
    final float[] specular = { 1, 1, 1, 32 };
    boolean specularSet;
    int mask;
    private boolean disposed;

    GPUPhongMaterial(PureGPUResourceFactory factory) {
        this.factory = factory;
    }

    @Override
    public void setDiffuseColor(float r, float g, float b, float a) {
        diffuse[0] = r;
        diffuse[1] = g;
        diffuse[2] = b;
        diffuse[3] = a;
    }

    @Override
    public void setSpecularColor(boolean set, float r, float g, float b, float power) {
        specularSet = set;
        specular[0] = r;
        specular[1] = g;
        specular[2] = b;
        specular[3] = power;
    }

    @Override
    public void setTextureMap(TextureMap map) {
        maps[map.getType().ordinal()] = map;
    }

    @Override
    public void lockTextureMaps() {
        mask = 0;
        for (int i = 0; i < maps.length; i++) {
            var map = maps[i];
            if (map == null || map.getImage() == null)
                continue;
            textures[i] = (GPUTexture) factory.getCachedTexture(map.getImage(), Texture.WrapMode.REPEAT);
            if (textures[i] != null)
                mask |= 1 << i;
        }
    }

    @Override
    public void unlockTextureMaps() {
        for (int i = 0; i < maps.length; i++) {
            if (textures[i] != null)
                textures[i].unlock();
            textures[i] = null;
        }
    }

    @Override
    public void dispose() {
        disposed = true;
    }

    @Override
    public boolean isValid() {
        return !disposed && !factory.isDisposed();
    }
}
