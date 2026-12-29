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

import org.glavo.purefx.internal.prism.sw.SWPhongMaterial.MapImage;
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
        double attenuation(double distance, double rx, double ry, double rz) {
            if (distance > range)
                return 0;
            double denominator = ca + distance * (la + distance * qa);
            if (denominator <= 0)
                return 0;
            if (outerCos <= -1)
                return 1 / denominator;
            double cos = toLight.x * rx + toLight.y * ry + toLight.z * rz;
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
        double albedoR, albedoG, albedoB;
        int opacity;
        if (colorMap == null) {
            opacity = (int) (255 * alpha + .5);
            if (opacity == 0)
                return 0;
            albedoR = diffuse.x;
            albedoG = diffuse.y;
            albedoB = diffuse.z;
        } else {
            int texel = colorMap.sample(u, v);
            int ta = texel >>> 24;
            opacity = (int) (ta * alpha + .5);
            if (opacity == 0)
                return 0;
            double invTa = 1.0 / ta;
            albedoR = diffuse.x * ((texel >> 16) & 255) * invTa;
            albedoG = diffuse.y * ((texel >> 8) & 255) * invTa;
            albedoB = diffuse.z * (texel & 255) * invTa;
        }

        Vec aw = a.world(), bw = b.world(), cw = c.world();
        double px = i * aw.x + j * bw.x + k * cw.x;
        double py = i * aw.y + j * bw.y + k * cw.y;
        double pz = i * aw.z + j * bw.z + k * cw.z;

        Vec an = a.normal(), bn = b.normal(), cn = c.normal();
        double nx = i * an.x + j * bn.x + k * cn.x;
        double ny = i * an.y + j * bn.y + k * cn.y;
        double nz = i * an.z + j * bn.z + k * cn.z;
        double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nLen > 0) {
            double inv = 1 / nLen;
            nx *= inv;
            ny *= inv;
            nz *= inv;
        } else {
            nx = ny = nz = 0;
        }

        if (bump != null) {
            Vec at = a.tangent(), bt = b.tangent(), ct = c.tangent();
            double tx = i * at.x + j * bt.x + k * ct.x;
            double ty = i * at.y + j * bt.y + k * ct.y;
            double tz = i * at.z + j * bt.z + k * ct.z;
            double tLen = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tLen > 0) {
                double inv = 1 / tLen;
                tx *= inv;
                ty *= inv;
                tz *= inv;
            } else {
                tx = ty = tz = 0;
            }
            Vec as = a.bitangent(), bs = b.bitangent(), cs = c.bitangent();
            double sx = i * as.x + j * bs.x + k * cs.x;
            double sy = i * as.y + j * bs.y + k * cs.y;
            double sz = i * as.z + j * bs.z + k * cs.z;
            double sLen = Math.sqrt(sx * sx + sy * sy + sz * sz);
            if (sLen > 0) {
                double inv = 1 / sLen;
                sx *= inv;
                sy *= inv;
                sz *= inv;
            } else {
                sx = sy = sz = 0;
            }
            int sample = bump.sample(u, v);
            double lx = ((sample >> 16) & 255) * (2.0 / 255.0) - 1.0;
            double ly = ((sample >> 8) & 255) * (2.0 / 255.0) - 1.0;
            double lz = (sample & 255) * (2.0 / 255.0) - 1.0;
            double bx = tx * lx + sx * ly + nx * lz;
            double by = ty * lx + sy * ly + ny * lz;
            double bz = tz * lx + sz * ly + nz * lz;
            double bLen = Math.sqrt(bx * bx + by * by + bz * bz);
            if (bLen > 0) {
                double inv = 1 / bLen;
                nx = bx * inv;
                ny = by * inv;
                nz = bz * inv;
            } else {
                nx = ny = nz = 0;
            }
        }

        double glossR = specular.x;
        double glossG = specular.y;
        double glossB = specular.z;
        double exponent = power;
        boolean hasSpecular = specular != Vec.ZERO && (glossR != 0 || glossG != 0 || glossB != 0);
        if (hasSpecular && specularMap != null) {
            int sample = specularMap.sample(u, v);
            double sr = ((sample >> 16) & 255) / 255.0;
            double sg = ((sample >> 8) & 255) / 255.0;
            double sb = (sample & 255) / 255.0;
            glossR *= sr;
            glossG *= sg;
            glossB *= sb;
            exponent *= .299 * sr + .587 * sg + .114 * sb;
            hasSpecular = glossR != 0 || glossG != 0 || glossB != 0;
        }

        double vx = 0, vy = 0, vz = 0;
        if (hasSpecular) {
            vx = eye.x - px;
            vy = eye.y - py;
            vz = eye.z - pz;
            double vLen = Math.sqrt(vx * vx + vy * vy + vz * vz);
            if (vLen > 0) {
                double inv = 1 / vLen;
                vx *= inv;
                vy *= inv;
                vz *= inv;
            } else {
                vx = vy = vz = 0;
            }
        }

        double colorR = ambient.x * albedoR;
        double colorG = ambient.y * albedoG;
        double colorB = ambient.z * albedoB;
        for (Light light : lights) {
            if (light == null)
                continue;
            double rx, ry, rz;
            double strength = 1;
            if (light.point) {
                double dx = light.position.x - px;
                double dy = light.position.y - py;
                double dz = light.position.z - pz;
                double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (distance == 0)
                    continue;
                double invDist = 1 / distance;
                rx = dx * invDist;
                ry = dy * invDist;
                rz = dz * invDist;
                strength = light.attenuation(distance, rx, ry, rz);
            } else {
                rx = light.toLight.x;
                ry = light.toLight.y;
                rz = light.toLight.z;
            }
            double cosine = nx * rx + ny * ry + nz * rz;
            if (cosine <= 0 || strength == 0)
                continue;
            double termR = albedoR * cosine;
            double termG = albedoG * cosine;
            double termB = albedoB * cosine;
            if (hasSpecular) {
                double hx = rx + vx;
                double hy = ry + vy;
                double hz = rz + vz;
                double hLen = Math.sqrt(hx * hx + hy * hy + hz * hz);
                if (hLen > 0) {
                    double inv = 1 / hLen;
                    hx *= inv;
                    hy *= inv;
                    hz *= inv;
                } else {
                    hx = hy = hz = 0;
                }
                double nh = nx * hx + ny * hy + nz * hz;
                if (nh > 0) {
                    double spec = Math.pow(nh, exponent);
                    termR += glossR * spec;
                    termG += glossG * spec;
                    termB += glossB * spec;
                }
            }
            colorR += light.color.x * termR * strength;
            colorG += light.color.y * termG * strength;
            colorB += light.color.z * termB * strength;
        }
        if (emission != null) {
            int sample = emission.sample(u, v);
            colorR += ((sample >> 16) & 255) / 255.0;
            colorG += ((sample >> 8) & 255) / 255.0;
            colorB += (sample & 255) / 255.0;
        }
        return opacity << 24 | channel(colorR, opacity) << 16 | channel(colorG, opacity) << 8
                | channel(colorB, opacity);
    }
}
