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

import com.sun.prism.Image;
import com.sun.prism.PhongMaterial;
import com.sun.prism.TextureMap;
import javafx.scene.image.PixelFormat;
import org.glavo.purefx.internal.prism.sw.Software3DShader.Vec;

import java.util.Arrays;

final class PureSWPhongMaterial implements PhongMaterial {
    private final PureSWResourceFactory factory;
    private final TextureMap[] maps = new TextureMap[MAX_MAP_TYPE];
    private final MapImage[] images = new MapImage[MAX_MAP_TYPE];
    private boolean disposed, specularSet;
    private Vec diffuse = Vec.WHITE, specular = Vec.WHITE;
    private float alpha = 1, power = 32;

    PureSWPhongMaterial(PureSWResourceFactory factory) {
        this.factory = factory;
    }

    @Override
    public void setDiffuseColor(float r, float g, float b, float a) {
        diffuse = new Vec(r, g, b);
        alpha = a;
    }

    @Override
    public void setSpecularColor(boolean set, float r, float g, float b, float power) {
        specularSet = set;
        specular = new Vec(r, g, b);
        this.power = power;
    }

    @Override
    public void setTextureMap(TextureMap map) {
        maps[map.getType().ordinal()] = map;
    }

    // Queued triangles retain their own immutable version of each image until the batch finishes.
    static final class MapImage {
        final Image image;
        final int serial;
        final TextureSampler sampler = new TextureSampler();
        final boolean opaque;

        MapImage(Image image, int serial) {
            this.image = image;
            this.serial = serial;
            int w = image.getWidth(), h = image.getHeight();
            int[] pixels = new int[Math.multiplyExact(w, h)];
            image.getPixels(0, 0, w, h, PixelFormat.getIntArgbPreInstance(), pixels, 0, w);
            sampler.setRepeat(pixels, w, h);
            boolean solid = true;
            for (int pixel : pixels) {
                if ((pixel >>> 24) != 255) {
                    solid = false;
                    break;
                }
            }
            opaque = solid;
        }

        int sample(double u, double v) {
            return sampler.sample(u * sampler.width, v * sampler.height);
        }
    }

    @Override
    public void lockTextureMaps() {
        for (int i = 0; i < maps.length; i++) {
            var map = maps[i];
            if (map == null)
                continue;
            var image = map.getImage();
            if (image == null) {
                images[i] = null;
            } else {
                int serial = image.getSerial().getIdRect().getKey();
                var old = images[i];
                if (old == null || old.image != image || old.serial != serial || map.isDirty()) {
                    images[i] = new MapImage(image, serial);
                }
            }
            map.setDirty(false);
        }
    }

    @Override
    public void unlockTextureMaps() {}

    Software3DShader shader(Vec ambient, Software3DShader.Light[] lights, Vec eye, float opacity) {
        lockTextureMaps();
        try {
            var highlight = specularSet || images[SPECULAR] != null ? specular : Vec.ZERO;
            return new Software3DShader(diffuse, alpha * opacity, highlight, power, images[DIFFUSE],
                    images[SPECULAR], images[BUMP], images[SELF_ILLUM], ambient, lights.clone(), eye);
        } finally {
            unlockTextureMaps();
        }
    }

    @Override
    public void dispose() {
        disposed = true;
        Arrays.fill(images, null);
        Arrays.fill(maps, null);
    }

    @Override
    public boolean isValid() {
        return !disposed && !factory.isDisposed();
    }
}
