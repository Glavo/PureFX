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

import org.glavo.purefx.internal.prism.sw.PureSWPhongMaterial.MapImage;
import org.glavo.purefx.internal.prism.sw.Software3DRasterizer.Vertex;

record Software3DShader(Vec diffuse, double alpha, Vec specular, double power,
        MapImage colorMap, MapImage specularMap, MapImage bump, MapImage emission,
        Vec ambient, Light[] lights, Vec eye) {
    record Vec(double x, double y, double z) {
        static final Vec ZERO = new Vec(0, 0, 0);
        static final Vec WHITE = new Vec(1, 1, 1);

        static Vec rgb(int argb) {
            return new Vec((argb >> 16 & 255) / 255.0, (argb >> 8 & 255) / 255.0, (argb & 255) / 255.0);
        }

        Vec add(Vec v) {
            return new Vec(x + v.x, y + v.y, z + v.z);
        }

        Vec sub(Vec v) {
            return new Vec(x - v.x, y - v.y, z - v.z);
        }

        Vec mul(Vec v) {
            return new Vec(x * v.x, y * v.y, z * v.z);
        }

        Vec scale(double f) {
            return new Vec(x * f, y * f, z * f);
        }

        double dot(Vec v) {
            return x * v.x + y * v.y + z * v.z;
        }

        Vec unit() {
            double len = Math.sqrt(dot(this));
            return len > 0 ? scale(1 / len) : ZERO;
        }

        Vec mix(Vec v, double t) {
            return scale(1 - t).add(v.scale(t));
        }

        static Vec interpolate(Vec a, Vec b, Vec c, double i, double j, double k) {
            return new Vec(i * a.x + j * b.x + k * c.x, i * a.y + j * b.y + k * c.y, i * a.z + j * b.z + k * c.z);
        }
    }

    record Light(Vec position, Vec color, double ca, double la, double qa, boolean point, double range,
            Vec toLight, double innerCos, double outerCos, double falloff) {
        double attenuation(double distance, Vec ray) {
            if (distance > range)
                return 0;
            double denominator = ca + distance * (la + distance * qa);
            if (denominator <= 0)
                return 0;
            if (outerCos <= -1)
                return 1 / denominator;
            double cos = toLight.dot(ray);
            if (cos < outerCos)
                return 0;
            if (cos >= innerCos)
                return 1 / denominator;
            return Math.pow((cos - outerCos) / (innerCos - outerCos), falloff) / denominator;
        }
    }

    boolean opaque() {
        return alpha == 1 && (colorMap == null || colorMap.opaque);
    }

    private static int channel(double value, int a) {
        return Math.clamp((int) (value * a + .5), 0, a);
    }

    int shade(Vertex a, Vertex b, Vertex c, double i, double j, double k) {
        double u = i * a.u() + j * b.u() + k * c.u();
        double v = i * a.v() + j * b.v() + k * c.v();
        int texel = colorMap == null ? -1 : colorMap.sample(u, v);
        int opacity = (int) ((texel >>> 24) * alpha + .5);
        if (opacity == 0)
            return 0;
        var albedo = diffuse.mul(Vec.rgb(texel)).scale(255.0 / (texel >>> 24));
        var position = Vec.interpolate(a.world(), b.world(), c.world(), i, j, k);
        var n = Vec.interpolate(a.normal(), b.normal(), c.normal(), i, j, k).unit();
        if (bump != null) {
            var t = Vec.interpolate(a.tangent(), b.tangent(), c.tangent(), i, j, k).unit();
            var s = Vec.interpolate(a.bitangent(), b.bitangent(), c.bitangent(), i, j, k).unit();
            var local = Vec.rgb(bump.sample(u, v)).scale(2).sub(Vec.WHITE);
            n = t.scale(local.x).add(s.scale(local.y)).add(n.scale(local.z)).unit();
        }
        var gloss = specular;
        double exponent = power;
        if (specularMap != null) {
            var rgb = Vec.rgb(specularMap.sample(u, v));
            gloss = gloss.mul(rgb);
            exponent *= .299 * rgb.x + .587 * rgb.y + .114 * rgb.z;
        }
        var view = eye.sub(position).unit();
        var color = ambient.mul(albedo);
        for (Light light : lights) {
            if (light == null)
                continue;
            var ray = light.toLight;
            double strength = 1;
            if (light.point) {
                var delta = light.position.sub(position);
                double distance = Math.sqrt(delta.dot(delta));
                if (distance == 0)
                    continue;
                ray = delta.scale(1 / distance);
                strength = light.attenuation(distance, ray);
            }
            double cosine = n.dot(ray);
            if (cosine <= 0 || strength == 0)
                continue;
            var term = albedo.scale(cosine);
            if (gloss != Vec.ZERO) {
                var half = ray.add(view).unit();
                term = term.add(gloss.scale(Math.pow(Math.max(0, n.dot(half)), exponent)));
            }
            color = color.add(light.color.mul(term).scale(strength));
        }
        if (emission != null)
            color = color.add(Vec.rgb(emission.sample(u, v)));
        return opacity << 24 | channel(color.x, opacity) << 16 | channel(color.y, opacity) << 8
                | channel(color.z, opacity);
    }
}
