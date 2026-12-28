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

import com.sun.javafx.geom.RectBounds;
import com.sun.javafx.geom.Rectangle;
import com.sun.javafx.geom.transform.GeneralTransform3D;
import com.sun.prism.Graphics;
import com.sun.prism.MeshView;
import org.glavo.purefx.internal.prism.sw.Software3DShader.Vec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

/** Tiled rasterizer for consecutive mesh draws on a software render target. */
final class Software3DRasterizer implements PureSWContext.Batch, PureRasterWorkers.Task {
    private static final int TILE = 64;
    private final PureSWRTTexture target;
    private final int stride, columns;
    private final ArrayList<Triangle>[] tiles;
    private final int[] active;
    private int count;
    private boolean depthTest;
    private float[] depth;
    private int[] pixels;

    @SuppressWarnings("unchecked")
    Software3DRasterizer(PureSWRTTexture target) {
        this.target = target;
        stride = target.getPhysicalWidth();
        columns = (stride + TILE - 1) / TILE;
        int rows = (target.getPhysicalHeight() + TILE - 1) / TILE;
        tiles = (ArrayList<Triangle>[]) new ArrayList<?>[columns * rows];
        active = new int[tiles.length];
    }

    void clearDepth(Rectangle clip) {
        if (depth == null || clip.isEmpty())
            return;
        for (int y = clip.y; y < clip.y + clip.height; y++) {
            int start = stride * y + clip.x;
            Arrays.fill(depth, start, start + clip.width, Float.POSITIVE_INFINITY);
        }
    }

    // Before projection w is the homogeneous coordinate. On screen it holds its reciprocal.
    record Vertex(double x, double y, double z, double w, double u, double v,
            Vec world, Vec normal, Vec tangent, Vec bitangent) {
        private static double row(GeneralTransform3D matrix, int i, double x, double y, double z) {
            return matrix.get(i) * x + matrix.get(i + 1) * y + matrix.get(i + 2) * z + matrix.get(i + 3);
        }

        private static Vec direction(GeneralTransform3D m, double x, double y, double z) {
            return new Vec(m.get(0) * x + m.get(1) * y + m.get(2) * z,
                    m.get(4) * x + m.get(5) * y + m.get(6) * z,
                    m.get(8) * x + m.get(9) * y + m.get(10) * z);
        }

        static Vertex transform(float[] data, int i, GeneralTransform3D clip,
                GeneralTransform3D world, GeneralTransform3D inverse, boolean bump) {
            double x = data[i], y = data[i + 1], z = data[i + 2];
            double a = data[i + 5], b = data[i + 6], c = data[i + 7], d = data[i + 8];
            // BaseMesh stores the normal, tangent and signed bitangent in a quaternion.
            double nx = 1 - 2 * (b * b + c * c), ny = 2 * (a * b + c * d), nz = 2 * (a * c - b * d);
            var normal = new Vec(inverse.get(0) * nx + inverse.get(4) * ny + inverse.get(8) * nz,
                    inverse.get(1) * nx + inverse.get(5) * ny + inverse.get(9) * nz,
                    inverse.get(2) * nx + inverse.get(6) * ny + inverse.get(10) * nz);
            Vec tangent = Vec.ZERO, bitangent = Vec.ZERO;
            if (bump) {
                tangent = direction(world, 2 * (a * b - c * d), 1 - 2 * (a * a + c * c), 2 * (b * c + a * d));
                bitangent = direction(world, 2 * (a * c + b * d), 2 * (b * c - a * d), 1 - 2 * (a * a + b * b))
                        .scale(d < 0 ? -1 : 1);
            }
            var position = new Vec(row(world, 0, x, y, z), row(world, 4, x, y, z), row(world, 8, x, y, z));
            return new Vertex(row(clip, 0, x, y, z), row(clip, 4, x, y, z), row(clip, 8, x, y, z),
                    row(clip, 12, x, y, z), data[i + 3], data[i + 4], position, normal, tangent, bitangent);
        }

        double distance(int plane) {
            return switch (plane) {
                case 0 -> w + x;
                case 1 -> w - x;
                case 2 -> w + y;
                case 3 -> w - y;
                case 4 -> w + z;
                default -> w - z;
            };
        }

        Vertex mix(Vertex other, double t) {
            double s = 1 - t;
            return new Vertex(x * s + other.x * t, y * s + other.y * t, z * s + other.z * t, w * s + other.w * t,
                    u * s + other.u * t, v * s + other.v * t, world.mix(other.world, t), normal.mix(other.normal, t),
                    tangent.mix(other.tangent, t), bitangent.mix(other.bitangent, t));
        }

        Vertex screen(int width, int height) {
            double invW = 1 / w;
            double sx = Math.rint((1 + x * invW) * width * 128) / 256;
            double sy = Math.rint((1 - y * invW) * height * 128) / 256;
            return new Vertex(sx, sy, z * invW, invW, u, v, world, normal, tangent, bitangent);
        }
    }

    void draw(Graphics g, GeneralTransform3D projection, PureSWMesh mesh, Software3DShader shader,
            int cull, boolean wireframe) {
        var clip = g.getFinalClipNoClone();
        if (clip.isEmpty() || shader.alpha() == 0)
            return;
        var world = new GeneralTransform3D().scale(1 / g.getPixelScaleFactorX(), 1 / g.getPixelScaleFactorY(), 1)
                .mul(g.getTransformNoClone());
        if (world.determinant() == 0)
            return;
        var inverse = world.copy().invert();
        projection.mul(g.getTransformNoClone());
        boolean test = g.isDepthBuffer() && g.isDepthTest();
        if (test != depthTest) {
            flush();
            depthTest = test;
        }
        if (test && depth == null) {
            depth = new float[stride * target.getPhysicalHeight()];
            Arrays.fill(depth, Float.POSITIVE_INFINITY);
        }
        var vertices = new Vertex[mesh.vertices.length / PureSWMesh.STRIDE];
        for (int i = 0; i < vertices.length; i++) {
            vertices[i] = Vertex.transform(mesh.vertices, i * PureSWMesh.STRIDE, projection, world, inverse,
                    shader.bump() != null);
        }

        // Clip in homogeneous coordinates, before dividing by w. Each plane adds at most one vertex.
        Vertex[] polygon = new Vertex[9], scratch = new Vertex[9];
        int w = target.getContentWidth(), h = target.getContentHeight();
        int[] indices = mesh.indices;
        for (int i = 0; i < indices.length; i += 3) {
            polygon[0] = vertices[indices[i]];
            polygon[1] = vertices[indices[i + 1]];
            polygon[2] = vertices[indices[i + 2]];
            int n = 3;
            for (int p = 0; p < 6 && n >= 3; p++) {
                int out = 0;
                Vertex previous = polygon[n - 1];
                double da = previous.distance(p);
                for (int j = 0; j < n; j++) {
                    Vertex next = polygon[j];
                    double db = next.distance(p);
                    if (da < 0 && db > 0 || da > 0 && db < 0) {
                        scratch[out++] = previous.mix(next, da / (da - db));
                    }
                    if (db >= 0)
                        scratch[out++] = next;
                    previous = next;
                    da = db;
                }
                Vertex[] temp = polygon;
                polygon = scratch;
                scratch = temp;
                n = out;
            }
            for (int j = 0; j < n; j++)
                polygon[j] = polygon[j].screen(w, h);
            for (int j = 2; j < n; j++) {
                submit(polygon[0], polygon[j - 1], polygon[j], clip, shader, cull, wireframe);
            }
        }
    }

    private static double edge(Vertex a, Vertex b, double x, double y) {
        return (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x);
    }

    private void submit(Vertex a, Vertex b, Vertex c, RectBounds clip, Software3DShader shader,
            int cull, boolean wireframe) {
        double area = edge(a, b, c.x, c.y);
        if (!Double.isFinite(area) || area == 0
                || (area < 0 ? cull == MeshView.CULL_FRONT : cull == MeshView.CULL_BACK)) {
            return;
        }
        int l = (int) Math.max(clip.getMinX(), Math.floor(Math.min(a.x, Math.min(b.x, c.x))));
        int t = (int) Math.max(clip.getMinY(), Math.floor(Math.min(a.y, Math.min(b.y, c.y))));
        int r = (int) Math.min(clip.getMaxX(), Math.ceil(Math.max(a.x, Math.max(b.x, c.x))));
        int d = (int) Math.min(clip.getMaxY(), Math.ceil(Math.max(a.y, Math.max(b.y, c.y))));
        if (l >= r || t >= d)
            return;
        if (pixels == null)
            pixels = (int[]) target.data();
        target.damage.add(l, t, r, d);
        var triangle = new Triangle(a, area < 0 ? c : b, area < 0 ? b : c, 1 / Math.abs(area),
                l, t, r, d, shader, wireframe);
        for (int y = t / TILE; y <= (d - 1) / TILE; y++) {
            for (int x = l / TILE; x <= (r - 1) / TILE; x++) {
                int id = y * columns + x;
                if (tiles[id] == null)
                    tiles[id] = new ArrayList<>();
                if (tiles[id].isEmpty())
                    active[count++] = id;
                tiles[id].add(triangle);
            }
        }
    }

    @Override
    public void flush() {
        if (count == 0)
            return;
        try {
            PureRasterWorkers.run(count, this);
        } finally {
            for (int i = 0; i < count; i++)
                tiles[active[i]].clear();
            count = 0;
            pixels = null;
        }
    }

    // Keep opaque draw order stable for ties. Translucent fragments read depth without writing it.
    private static final Comparator<Triangle> ORDER = Comparator
            .comparingDouble(t -> t.shader.opaque() ? Double.NEGATIVE_INFINITY : -(t.a.z + t.b.z + t.c.z));

    @Override
    public void run(int index) {
        int id = active[index];
        int x = id % columns * TILE, y = id / columns * TILE;
        var tile = tiles[id];
        if (depthTest)
            tile.sort(ORDER);
        for (var triangle : tile)
            triangle.render(x, y, pixels, stride, depthTest ? depth : null);
    }

    private record Triangle(Vertex a, Vertex b, Vertex c, double inverseArea,
            int left, int top, int right, int bottom, Software3DShader shader, boolean wireframe) {
        private static boolean topLeft(Vertex a, Vertex b) {
            return b.y < a.y || b.y == a.y && b.x > a.x;
        }

        private static double length(Vertex a, Vertex b) {
            return Math.hypot(a.x - b.x, a.y - b.y);
        }

        void render(int x0, int y0, int[] pixels, int stride, float[] depth) {
            int l = Math.max(left, x0), r = Math.min(right, x0 + TILE);
            int t = Math.max(top, y0), d = Math.min(bottom, y0 + TILE);
            boolean ab = topLeft(a, b), bc = topLeft(b, c), ca = topLeft(c, a);
            double da = wireframe ? length(b, c) : 0;
            double db = wireframe ? length(c, a) : 0;
            double dc = wireframe ? length(a, b) : 0;
            for (int y = t; y < d; y++) {
                for (int x = l; x < r; x++) {
                    double i = edge(b, c, x + .5, y + .5);
                    double j = edge(c, a, x + .5, y + .5);
                    double k = edge(a, b, x + .5, y + .5);
                    if (i < 0 || j < 0 || k < 0 || i == 0 && !bc || j == 0 && !ca || k == 0 && !ab)
                        continue;
                    if (wireframe && i > da && j > db && k > dc)
                        continue;
                    int index = y * stride + x;
                    float z = (float) ((i * a.z + j * b.z + k * c.z) * inverseArea);
                    if (depth != null && z > depth[index])
                        continue;
                    // Depth is linear in screen space. Other attributes need perspective correction.
                    i *= a.w;
                    j *= b.w;
                    k *= c.w;
                    double scale = 1 / (i + j + k);
                    int color = shader.shade(a, b, c, i * scale, j * scale, k * scale);
                    if (color == 0)
                        continue;
                    if (depth != null && shader.opaque())
                        depth[index] = z;
                    pixels[index] = ARGB.over(color, pixels[index]);
                }
            }
        }
    }
}
